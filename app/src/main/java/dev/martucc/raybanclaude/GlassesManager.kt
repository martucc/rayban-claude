package dev.martucc.raybanclaude

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.meta.wearable.dat.camera.addCamera
import com.meta.wearable.dat.camera.removeCamera
import com.meta.wearable.dat.camera.types.PhotoData
import com.meta.wearable.dat.camera.types.StreamConfiguration
import com.meta.wearable.dat.camera.types.StreamState
import com.meta.wearable.dat.camera.types.VideoQuality
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.AutoDeviceSelector
import com.meta.wearable.dat.core.session.DeviceSession
import com.meta.wearable.dat.core.session.DeviceSessionState
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import com.meta.wearable.dat.core.types.RegistrationState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tutto quello che riguarda gli occhiali tramite il Meta Wearables DAT SDK:
 * registrazione con l'app Meta AI, sessione col dispositivo e foto "al volo".
 *
 * La fotocamera NON resta accesa: quando Claude chiede di guardare, accendiamo lo stream,
 * scattiamo e spegniamo subito. Risparmia batteria e il LED privacy si accende solo quando serve.
 */
class GlassesManager(private val context: Context, private val scope: CoroutineScope) {

  data class State(
      val registration: RegistrationState = RegistrationState.UNAVAILABLE,
      val hasDevice: Boolean = false,
      val session: DeviceSessionState = DeviceSessionState.IDLE,
      val cameraPermission: Boolean? = null,
      val lastError: String? = null,
  )

  private val _state = MutableStateFlow(State())
  val state: StateFlow<State> = _state.asStateFlow()

  // Lazy: AutoDeviceSelector richiede Wearables.initialize(), che avviene dopo i permessi
  // Bluetooth. Crearlo nel costruttore faceva crashare l'app all'avvio.
  private val selector by lazy { AutoDeviceSelector() }
  private var session: DeviceSession? = null
  private var sessionJobs = mutableListOf<Job>()
  private val cameraMutex = Mutex()
  private var started = false

  /** Da chiamare dopo Wearables.initialize(). */
  fun start() {
    if (started) return
    started = true
    scope.launch {
      Wearables.registrationState.collect { reg ->
        _state.value = _state.value.copy(registration = reg)
        if (reg == RegistrationState.REGISTERED) {
          refreshCameraPermission()
          ensureSession()
        }
      }
    }
    scope.launch {
      Wearables.devices.collect { devices ->
        _state.value = _state.value.copy(hasDevice = devices.isNotEmpty())
        if (devices.isNotEmpty() && _state.value.registration == RegistrationState.REGISTERED) {
          ensureSession()
        }
      }
    }
    scope.launch {
      Wearables.registrationErrorStream.collect { err -> setError("Registrazione: ${err.description}") }
    }
  }

  fun register(activity: Activity) = Wearables.startRegistration(activity)

  fun unregister(activity: Activity) = Wearables.startUnregistration(activity)

  suspend fun refreshCameraPermission() {
    if (!started) return
    Wearables.checkPermissionStatus(Permission.CAMERA)
        .onSuccess { status ->
          _state.value = _state.value.copy(cameraPermission = status == PermissionStatus.Granted)
        }
        .onFailure { error, _ -> Log.w(TAG, "checkPermission: ${error.description}") }
  }

  fun onCameraPermissionResult(granted: Boolean) {
    _state.value = _state.value.copy(cameraPermission = granted)
  }

  /** Crea (o ricrea) la sessione col dispositivo se non ce n'e' una viva. */
  fun ensureSession() {
    if (!started) return
    val current = session
    if (current != null && current.state.value !in TERMINAL_SESSION) return
    sessionJobs.forEach { it.cancel() }
    sessionJobs.clear()
    Wearables.createSession(selector)
        .onSuccess { created ->
          session = created
          sessionJobs +=
              scope.launch {
                created.state.collect { s -> _state.value = _state.value.copy(session = s) }
              }
          sessionJobs +=
              scope.launch {
                created.errors.collect { e -> setError("Sessione: ${e.description}") }
              }
          created.start()
        }
        .onFailure { error, _ -> setError("Impossibile collegarsi agli occhiali: ${error.description}") }
  }

  fun clearError() {
    _state.value = _state.value.copy(lastError = null)
  }

  /**
   * Scatta una foto dagli occhiali e la restituisce come JPEG ridimensionato (lato lungo max
   * 1568px, la dimensione che Claude usa senza ridimensionare). Null se qualcosa va storto; il
   * motivo finisce in [State.lastError].
   */
  suspend fun takePhotoJpeg(): ByteArray? =
      cameraMutex.withLock {
        if (!started) {
          setError("Occhiali non ancora pronti: concedi il permesso Bluetooth all'app.")
          return null
        }
        if (_state.value.cameraPermission != true) {
          setError("Manca il permesso fotocamera degli occhiali: premi \"Autorizza fotocamera\".")
          return null
        }
        ensureSession()
        val s = session ?: return null
        val ready =
            withTimeoutOrNull(SESSION_TIMEOUT_MS) {
              s.state.first { it == DeviceSessionState.STARTED }
            }
        if (ready == null) {
          setError("Gli occhiali non rispondono. Sono aperti e collegati?")
          return null
        }

        val camera =
            s.addCamera(StreamConfiguration(videoQuality = VideoQuality.HIGH, frameRate = 15))
                .fold(
                    { it },
                    { error, _ ->
                      setError("Fotocamera: ${error.description}")
                      null
                    },
                ) ?: return null

        try {
          val stream = camera.stream
          val startError = stream.start().errorOrNull()
          if (startError != null) {
            setError("Stream: ${startError.description}")
            return null
          }
          val streaming =
              withTimeoutOrNull(STREAM_TIMEOUT_MS) {
                stream.state.first { it == StreamState.STREAMING }
              }
          if (streaming == null) {
            setError("La fotocamera degli occhiali non parte (piegati? troppo caldi?).")
            return null
          }
          // Lascia stabilizzare esposizione e messa a fuoco.
          delay(WARMUP_MS)
          val photo =
              stream
                  .capturePhoto()
                  .fold(
                      { it },
                      { error, _ ->
                        setError("Scatto fallito: ${error.description}")
                        null
                      },
                  ) ?: return null
          return withContext(Dispatchers.Default) { toJpeg(photo) }
        } finally {
          runCatching { camera.stop() }
          runCatching { s.removeCamera() }
        }
      }

  private fun toJpeg(photo: PhotoData): ByteArray? {
    val bitmap =
        when (photo) {
          is PhotoData.Bitmap -> photo.bitmap
          is PhotoData.HEIC -> {
            val buf = photo.data.duplicate().apply { rewind() }
            val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            rotateByExif(decoded, bytes)
          }
        }
    val scaled = scaleDown(bitmap, MAX_EDGE)
    return ByteArrayOutputStream().use { out ->
      scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
      out.toByteArray()
    }
  }

  private fun rotateByExif(bitmap: Bitmap, bytes: ByteArray): Bitmap {
    val orientation =
        runCatching {
              ByteArrayInputStream(bytes).use {
                ExifInterface(it)
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
              }
            }
            .getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val degrees =
        when (orientation) {
          ExifInterface.ORIENTATION_ROTATE_90 -> 90f
          ExifInterface.ORIENTATION_ROTATE_180 -> 180f
          ExifInterface.ORIENTATION_ROTATE_270 -> 270f
          else -> return bitmap
        }
    val m = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
  }

  private fun scaleDown(bitmap: Bitmap, maxEdge: Int): Bitmap {
    val longEdge = maxOf(bitmap.width, bitmap.height)
    if (longEdge <= maxEdge) return bitmap
    val ratio = maxEdge.toFloat() / longEdge
    return Bitmap.createScaledBitmap(
        bitmap,
        (bitmap.width * ratio).toInt(),
        (bitmap.height * ratio).toInt(),
        true,
    )
  }

  private fun setError(msg: String) {
    Log.w(TAG, msg)
    _state.value = _state.value.copy(lastError = msg)
  }

  companion object {
    private const val TAG = "GlassesManager"
    private const val SESSION_TIMEOUT_MS = 10_000L
    private const val STREAM_TIMEOUT_MS = 10_000L
    private const val WARMUP_MS = 600L
    private const val MAX_EDGE = 1568
    private val TERMINAL_SESSION = setOf(DeviceSessionState.STOPPING, DeviceSessionState.STOPPED)
  }
}
