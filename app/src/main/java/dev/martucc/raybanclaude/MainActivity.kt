package dev.martucc.raybanclaude

import android.Manifest
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import dev.martucc.raybanclaude.ui.MainScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

  private val vm: MainViewModel by viewModels()

  private val androidPermissions =
      registerForActivityResult(RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.BLUETOOTH_CONNECT] == true) initSdk()
      }

  // Il permesso fotocamera degli occhiali si concede nell'app Meta AI.
  private val glassesCameraPermission =
      registerForActivityResult(Wearables.RequestPermissionContract()) { result ->
        val status = result.getOrDefault(PermissionStatus.Denied)
        vm.glasses.onCameraPermissionResult(status == PermissionStatus.Granted)
      }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      MainScreen(
          vm = vm,
          onRegister = { vm.glasses.register(this) },
          onUnregister = { vm.glasses.unregister(this) },
          onRequestCamera = { glassesCameraPermission.launch(Permission.CAMERA) },
      )
    }
  }

  override fun onStart() {
    super.onStart()
    androidPermissions.launch(
        arrayOf(
            Manifest.permission.BLUETOOTH,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.RECORD_AUDIO,
        )
    )
    if (sdkInitialized) lifecycleScope.launch { vm.glasses.refreshCameraPermission() }
  }

  private fun initSdk() {
    if (sdkInitialized) {
      vm.onSdkReady()
      return
    }
    Wearables.initialize(applicationContext)
        .onSuccess {
          sdkInitialized = true
          vm.onSdkReady()
        }
        .onFailure { error, _ -> Log.e("MainActivity", "DAT init: ${error.description}") }
  }

  companion object {
    // Una volta per processo: l'SDK vive piu' a lungo dell'Activity.
    @Volatile private var sdkInitialized = false
  }
}
