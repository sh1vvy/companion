package com.sh1vvy.companion.standby

import android.Manifest
import android.app.KeyguardManager
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sh1vvy.companion.R
import com.sh1vvy.companion.muse.CallCamera
import kotlinx.coroutines.delay

class CameraSwitch internal constructor(
    internal val state: CallCamera.State,
    internal val hint: Int? = null,
    internal val change: (Boolean) -> Unit,
)

@Composable
internal fun cameraSwitch(camera: CallCamera): CameraSwitch? {
    val activity = LocalActivity.current ?: return null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state by camera.status.collectAsStateWithLifecycle()
    DisposableEffect(camera) {
        onDispose { camera.off() }
    }
    var hint by remember { mutableStateOf<Int?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Consent to Android access is separate from sharing, even if the dialog interrupted this call.
        hint = if (granted) R.string.camera_ready else R.string.camera_denied
    }
    LaunchedEffect(hint, state) {
        if (state == CallCamera.State.Failed) hint = R.string.camera_failed
        delay(5_000)
        hint = null
        if (camera.status.value == CallCamera.State.Failed) camera.off()
    }
    return CameraSwitch(state, hint) { on ->
        hint = null
        if (!on) camera.off()
        else {
            val foreground = activity.hasWindowFocus() && lifecycle.currentState == Lifecycle.State.RESUMED &&
                activity.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false
            val granted = activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            if (foreground && !granted) permission.launch(Manifest.permission.CAMERA)
            else camera.enable(foreground, granted)
        }
    }
}
