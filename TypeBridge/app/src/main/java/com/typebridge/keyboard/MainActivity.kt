package com.typebridge.keyboard

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.util.concurrent.Executor

class MainActivity : ComponentActivity() {
    private var hid: BluetoothHidDevice? = null
    private var connected: BluetoothDevice? = null
    private var registered = false
    private var status by mutableStateOf("Not connected")
    private var pairedDevices by mutableStateOf<List<BluetoothDevice>>(emptyList())
    private var hidSupported by mutableStateOf<Boolean?>(null)
    private val adapter: BluetoothAdapter? get() = BluetoothAdapter.getDefaultAdapter()

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(
            pluggedDevice: BluetoothDevice?,
            registeredNow: Boolean
        ) {
            registered = registeredNow
            status = if (registeredNow) "Keyboard ready — pair from the other device"
                     else "Keyboard registration unavailable"
            refreshPaired()
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connected = device
                    status = "Connected to ${safeName(device)}"
                }
                BluetoothProfile.STATE_CONNECTING -> status = "Connecting…"
                BluetoothProfile.STATE_DISCONNECTED -> {
                    connected = null
                    status = "Disconnected"
                }
                BluetoothProfile.STATE_DISCONNECTING -> status = "Disconnecting…"
            }
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                hid = proxy as BluetoothHidDevice
                registerKeyboard()
            }
        }
        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                hid = null
                registered = false
                connected = null
                status = "Bluetooth HID service disconnected"
            }
        }
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val allGranted = grants.values.all { it }
            if (allGranted) startKeyboard()
            else status = "Bluetooth permissions are required"
        }

    private val discoverableLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refreshPaired()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hidSupported = packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)
        setContent {
            TypeBridgeScreen(
                status = status,
                supported = hidSupported == true,
                registered = registered,
                devices = pairedDevices,
                connectedAddress = connected?.address,
                onEnable = { requestBluetoothPermissions() },
                onDiscoverable = { makeDiscoverable() },
                onRefresh = { refreshPaired() },
                onConnect = { connect(it) },
                onDisconnect = { disconnect() },
                onSend = { sendText(it) },
                onKey = { sendSpecialKey(it) }
            )
        }
    }

    private fun requestBluetoothPermissions() {
        val required = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            required += Manifest.permission.BLUETOOTH_CONNECT
            required += Manifest.permission.BLUETOOTH_ADVERTISE
        }
        val missing = required.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) startKeyboard()
        else permissionLauncher.launch(missing.toTypedArray())
    }

    @Suppress("DEPRECATION")
    private fun startKeyboard() {
        val bt = adapter
        if (bt == null) {
            status = "This device has no Bluetooth adapter"
            return
        }
        if (!bt.isEnabled) {
            status = "Turn on Bluetooth in Android Settings, then tap Enable again"
            return
        }
        status = "Starting Bluetooth keyboard…"
        val ok = bt.getProfileProxy(this, profileListener, BluetoothProfile.HID_DEVICE)
        if (!ok) status = "This phone does not expose the Bluetooth HID Device profile"
    }

    private fun registerKeyboard() {
        val descriptor = byteArrayOf(
            0x05,0x01, 0x09,0x06, 0xA1.toByte(),0x01,
            0x05,0x07, 0x19,0xE0.toByte(), 0x29,0xE7.toByte(),
            0x15,0x00, 0x25,0x01, 0x75,0x01, 0x95,0x08, 0x81.toByte(),0x02,
            0x95,0x01, 0x75,0x08, 0x81.toByte(),0x01,
            0x95,0x05, 0x75,0x01, 0x05,0x08, 0x19,0x01, 0x29,0x05,
            0x91.toByte(),0x02, 0x95,0x01, 0x75,0x03, 0x91.toByte(),0x01,
            0x95,0x06, 0x75,0x08, 0x15,0x00, 0x25,0x65, 0x05,0x07,
            0x19,0x00, 0x29,0x65, 0x81.toByte(),0x00, 0xC0.toByte()
        )
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "TypeBridge Keyboard",
            "Bluetooth keyboard from TypeBridge",
            "TypeBridge",
            BluetoothHidDevice.SUBCLASS1_KEYBOARD,
            descriptor
        )
        val executor = Executor { command -> runOnUiThread(command) }
        val accepted = hid?.registerApp(sdp, null, null, executor, hidCallback) ?: false
        if (!accepted) status = "Could not register HID keyboard on this phone"
    }

    @Suppress("DEPRECATION")
    private fun makeDiscoverable() {
        if (Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_ADVERTISE)
            != PackageManager.PERMISSION_GRANTED) {
            requestBluetoothPermissions()
            return
        }
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
            putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
        }
        discoverableLauncher.launch(intent)
    }

    private fun refreshPaired() {
        try {
            pairedDevices = adapter?.bondedDevices?.toList()?.sortedBy { safeName(it) } ?: emptyList()
        } catch (_: SecurityException) {
            status = "Bluetooth permission missing"
        }
    }

    private fun connect(device: BluetoothDevice) {
        try {
            if (!registered) {
                status = "Enable the keyboard first"
                return
            }
            status = "Requesting connection to ${safeName(device)}…"
            hid?.connect(device)
        } catch (_: SecurityException) {
            status = "Bluetooth permission missing"
        }
    }

    private fun disconnect() {
        try {
            connected?.let { hid?.disconnect(it) }
        } catch (_: SecurityException) {
            status = "Could not disconnect"
        }
    }

    private fun sendText(text: String) {
        val device = connected
        if (device == null) {
            status = "Connect to a host before sending text"
            return
        }
        var sent = 0
        text.forEach { ch ->
            val key = HidKey.fromChar(ch)
            if (key != null && sendKeyReport(device, key.first, key.second)) sent++
        }
        status = "Sent $sent of ${text.length} characters (US keyboard layout)"
    }

    private fun sendSpecialKey(name: String) {
        val device = connected ?: run {
            status = "Connect to a host first"
            return
        }
        val code = when (name) {
            "Enter" -> 0x28
            "Backspace" -> 0x2A
            "Tab" -> 0x2B
            "Escape" -> 0x29
            "Up" -> 0x52
            "Down" -> 0x51
            "Left" -> 0x50
            "Right" -> 0x4F
            else -> return
        }
        sendKeyReport(device, 0, code)
    }

    private fun sendKeyReport(device: BluetoothDevice, modifier: Int, keyCode: Int): Boolean {
        return try {
            val pressed = byteArrayOf(modifier.toByte(), 0, keyCode.toByte(), 0, 0, 0, 0, 0)
            val released = ByteArray(8)
            val pressOk = hid?.sendReport(device, 0, pressed) ?: false
            val releaseOk = hid?.sendReport(device, 0, released) ?: false
            pressOk && releaseOk
        } catch (_: SecurityException) {
            status = "Bluetooth permission missing"
            false
        }
    }

    private fun safeName(device: BluetoothDevice): String =
        try { device.name ?: "Bluetooth device" } catch (_: SecurityException) { "Bluetooth device" }

    override fun onDestroy() {
        // Keep the profile proxy lifecycle simple for this first foreground-only version.
        super.onDestroy()
    }
}

private object HidKey {
    // Returns modifier byte and USB HID keyboard usage for basic US-layout characters.
    fun fromChar(c: Char): Pair<Int, Int>? {
        if (c in 'a'..'z') return 0 to (0x04 + c.code - 'a'.code)
        if (c in 'A'..'Z') return 0x02 to (0x04 + c.code - 'A'.code)
        if (c in '1'..'9') return 0 to (0x1E + c.code - '1'.code)
        if (c == '0') return 0 to 0x27
        if (c == ' ') return 0 to 0x2C
        if (c == '\n' || c == '\r') return 0 to 0x28
        if (c == '\t') return 0 to 0x2B
        if (c == '!') return 0x02 to 0x1E
        if (c == '@') return 0x02 to 0x1F
        if (c == '#') return 0x02 to 0x20
        if (c == '$') return 0x02 to 0x21
        if (c == '%') return 0x02 to 0x22
        if (c == '^') return 0x02 to 0x23
        if (c == '&') return 0x02 to 0x24
        if (c == '*') return 0x02 to 0x25
        if (c == '(') return 0x02 to 0x26
        if (c == ')') return 0x02 to 0x27
        val plain = mapOf(
            '-' to 0x2D, '=' to 0x2E, '[' to 0x2F, ']' to 0x30,
            '\\' to 0x31, ';' to 0x33, '\'' to 0x34, '`' to 0x35,
            ',' to 0x36, '.' to 0x37, '/' to 0x38
        )
        plain[c]?.let { return 0 to it }
        val shifted = mapOf(
            '_' to 0x2D, '+' to 0x2E, '{' to 0x2F, '}' to 0x30,
            '|' to 0x31, ':' to 0x33, '"' to 0x34, '~' to 0x35,
            '<' to 0x36, '>' to 0x37, '?' to 0x38
        )
        shifted[c]?.let { return 0x02 to it }
        return null
    }
}

@Composable
private fun TypeBridgeScreen(
    status: String,
    supported: Boolean,
    registered: Boolean,
    devices: List<BluetoothDevice>,
    connectedAddress: String?,
    onEnable: () -> Unit,
    onDiscoverable: () -> Unit,
    onRefresh: () -> Unit,
    onConnect: (BluetoothDevice) -> Unit,
    onDisconnect: () -> Unit,
    onSend: (String) -> Unit,
    onKey: (String) -> Unit
) {
    var message by remember { mutableStateOf("") }
    val bg = Color(0xFF0B1220)
    val panel = Color(0xFF151F30)
    val cyan = Color(0xFF35D5E8)

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = cyan, secondary = Color(0xFF8DECF5),
            background = bg, surface = panel, onSurface = Color(0xFFEAF2FA)
        )
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = bg) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Text("TYPEBRIDGE", color = cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Text("Bluetooth Keyboard", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text("Turn your phone into a wireless keyboard", color = Color.LightGray)
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (connectedAddress != null) Icons.Default.BluetoothConnected else Icons.Default.Bluetooth,
                                    contentDescription = null, tint = cyan
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(status, color = Color.White, fontWeight = FontWeight.Medium)
                            }
                            Text(
                                if (!supported) "Bluetooth hardware not detected"
                                else if (registered) "HID keyboard service is registered"
                                else "Enable the Bluetooth keyboard to begin",
                                color = Color.LightGray, fontSize = 12.sp
                            )
                            Button(onClick = onEnable, modifier = Modifier.fillMaxWidth()) {
                                Text("Enable Bluetooth Keyboard")
                            }
                            OutlinedButton(onClick = onDiscoverable, modifier = Modifier.fillMaxWidth()) {
                                Text("Make phone discoverable for pairing")
                            }
                        }
                    }
                }
                item {
                    Text("PAIRED DEVICES", color = cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 2.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Select a PC, TV or other HID host", color = Color.LightGray, modifier = Modifier.weight(1f))
                        TextButton(onClick = onRefresh) { Text("Refresh") }
                    }
                }
                if (devices.isEmpty()) {
                    item {
                        Text("No paired devices found. Pair this phone from the Bluetooth settings on your PC or TV, then refresh.",
                            color = Color.LightGray, fontSize = 13.sp)
                    }
                }
                items(devices) { device ->
                    Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(try { device.name ?: "Bluetooth device" } catch (_: SecurityException) { "Bluetooth device" },
                                    color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text(device.address, color = Color.Gray, fontSize = 11.sp)
                            }
                            Button(onClick = { onConnect(device) }) { Text("Connect") }
                        }
                    }
                }
                item {
                    Text("TYPE AND SEND", color = cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 2.sp)
                    Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            BasicTextField(
                                value = message,
                                onValueChange = { message = it },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp)
                                    .background(Color(0xFF0B1220), RoundedCornerShape(12.dp)).padding(12.dp),
                                textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 16.sp),
                                decorationBox = { inner ->
                                    if (message.isEmpty()) Text("Write something to type on the connected device…", color = Color.Gray)
                                    inner()
                                }
                            )
                            Button(onClick = { onSend(message) }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.Send, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Send text to connected device")
                            }
                            Text("Basic US keyboard characters are supported in this starter version.", color = Color.Gray, fontSize = 11.sp)
                        }
                    }
                }
                item {
                    Text("QUICK KEYS", color = cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 2.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Enter", "Backspace", "Tab", "Escape").forEach { key ->
                            OutlinedButton(onClick = { onKey(key) }, contentPadding = PaddingValues(horizontal = 10.dp)) {
                                Text(key, fontSize = 11.sp)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Up", "Down", "Left", "Right").forEach { key ->
                            OutlinedButton(onClick = { onKey(key) }) { Text(key) }
                        }
                    }
                }
                item {
                    Text("Pairing tip: On the receiving device, open Bluetooth settings and pair with “TypeBridge Keyboard” after enabling the keyboard here.",
                        color = Color.Gray, fontSize = 12.sp)
                }
            }
        }
    }
}
