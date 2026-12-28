package com.example.psp.ui

import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

@Composable
fun rememberWirelessControllerConnected(): Boolean {
  val context = LocalContext.current
  var isConnected by remember { mutableStateOf(checkGamepads(context)) }

  DisposableEffect(context) {
    val listener = object : InputManager.InputDeviceListener {
      override fun onInputDeviceAdded(deviceId: Int) {
        isConnected = checkGamepads(context)
      }
      override fun onInputDeviceRemoved(deviceId: Int) {
        isConnected = checkGamepads(context)
      }
      override fun onInputDeviceChanged(deviceId: Int) {
        isConnected = checkGamepads(context)
      }
    }
    val im = context.getSystemService(Context.INPUT_SERVICE) as? InputManager
    im?.registerInputDeviceListener(listener, null)
    isConnected = checkGamepads(context)

    onDispose {
      im?.unregisterInputDeviceListener(listener)
    }
  }

  return isConnected
}

private fun checkGamepads(context: Context): Boolean {
  val deviceIds = InputDevice.getDeviceIds()
  for (id in deviceIds) {
    val dev = InputDevice.getDevice(id) ?: continue
    if (dev.isVirtual) continue
    val sources = dev.sources
    val isGamepadOrJoystick = (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
      (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
      dev.name.contains("Wireless Controller", true) ||
      dev.name.contains("Gamepad", true) ||
      dev.name.contains("Xbox", true) ||
      dev.name.contains("DualShock", true) ||
      dev.name.contains("DualSense", true) ||
      dev.name.contains("Controller", true)
    if (isGamepadOrJoystick) return true
  }
  return false
}
