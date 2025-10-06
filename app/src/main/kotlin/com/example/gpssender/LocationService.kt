package com.example.gpssender

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.annotation.RequiresPermission
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

class LocationService : Service() {

    companion object {
        private const val TAG = "LocationService"
        private const val NOTIFICATION_ID = 1
        private const val CHANNEL_ID = "location_channel"
    }

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var locationCallback: LocationCallback
    private var isCallbackRegistered = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "=== LocationService onCreate ===")

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "GPSSender::LocationWakeLock"
        )
        wakeLock?.acquire(10 * 60 * 1000L)
        Log.d(TAG, "✓ WakeLock adquirido")
    }

    @RequiresPermission(allOf = [Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION])
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "=== LocationService onStartCommand ===")
        Log.d(TAG, "flags: $flags, startId: $startId")

        try {
            val notification = createNotification("Inicializando servicio de ubicación…")
            startForeground(NOTIFICATION_ID, notification)
            Log.d(TAG, "✓ Servicio puesto en foreground")

            if (!hasLocationPermission()) {
                Log.e(TAG, "✗ No hay permisos de ubicación")
                stopSelf()
                return START_NOT_STICKY
            }

            if (isCallbackRegistered) {
                Log.d(TAG, "Callback ya registrado, saltando registro")
                return START_STICKY
            }

            setupLocationCallback()

            val request = LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY,
                10_000L
            ).apply {
                setMinUpdateIntervalMillis(5_000L)
                setMaxUpdateDelayMillis(15_000L)
            }.build()

            Log.d(TAG, "Solicitando actualizaciones de ubicación...")

            fusedLocationClient.lastLocation.addOnSuccessListener { location ->
                if (location != null) {
                    Log.d(TAG, "Última ubicación conocida: ${location.latitude}, ${location.longitude}")
                    sendLocationToServer(location)
                } else {
                    Log.d(TAG, "No hay última ubicación conocida")
                }
            }

            fusedLocationClient.requestLocationUpdates(
                request,
                locationCallback,
                mainLooper
            )

            isCallbackRegistered = true
            Log.d(TAG, "✓ Actualizaciones de ubicación solicitadas exitosamente")

        } catch (e: SecurityException) {
            Log.e(TAG, "✗ SecurityException al solicitar ubicación", e)
            stopSelf()
            return START_NOT_STICKY
        } catch (e: Exception) {
            Log.e(TAG, "✗ Error al iniciar servicio", e)
            stopSelf()
            return START_NOT_STICKY
        }

        return START_STICKY
    }

    private fun hasLocationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun setupLocationCallback() {
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                Log.d(TAG, "onLocationResult recibido con ${result.locations.size} ubicaciones")
                for (location in result.locations) {
                    Log.d(TAG, "Ubicación: lat=${location.latitude}, lon=${location.longitude}")
                    sendLocationToServer(location)
                }
            }

            override fun onLocationAvailability(availability: LocationAvailability) {
                Log.d(TAG, "onLocationAvailability: ${availability.isLocationAvailable}")
                if (!availability.isLocationAvailable) {
                    Log.w(TAG, "⚠ Ubicación no disponible")
                }
            }
        }
    }

    override fun onDestroy() {
        Log.d(TAG, "=== LocationService onDestroy ===")
        super.onDestroy()

        wakeLock?.let {
            if (it.isHeld) {
                it.release()
                Log.d(TAG, "✓ WakeLock liberado")
            }
        }

        if (isCallbackRegistered) {
            try {
                fusedLocationClient.removeLocationUpdates(locationCallback)
                isCallbackRegistered = false
                Log.d(TAG, "✓ Actualizaciones de ubicación removidas")
            } catch (e: Exception) {
                Log.e(TAG, "✗ Error al remover actualizaciones", e)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotification(content: String): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Seguimiento de ubicación",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Notificación del servicio de ubicación en segundo plano"
            }
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Recorrido activo")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun sendLocationToServer(location: Location) {
        Thread {
            try {
                val client = okhttp3.OkHttpClient()

                val json = """
                {
                    "latitude": ${location.latitude},
                    "longitude": ${location.longitude},
                    "timestamp": "${System.currentTimeMillis()}",
                    "accuracy": ${location.accuracy},
                    "speed": ${location.speed}
                }
                """.trimIndent()

                Log.d(TAG, "Enviando al servidor: $json")

                val mediaType = "application/json; charset=utf-8".toMediaType()
                val body = json.toRequestBody(mediaType)

                val request = okhttp3.Request.Builder()
                    .url("http://192.168.1.24:8000/api/temporal/1")
                    .post(body)
                    .build()

                val response = client.newCall(request).execute()
                if (response.isSuccessful) {
                    Log.d(TAG, "✓ Ubicación enviada exitosamente")
                    updateNotification("Última actualización: ${getCurrentTime()}")
                } else {
                    Log.e(TAG, "✗ Error en POST: ${response.code} - ${response.message}")
                }
                response.close()

            } catch (e: Exception) {
                Log.e(TAG, "✗ Excepción al enviar ubicación", e)
            }
        }.start()
    }

    private fun updateNotification(text: String) {
        val notification = createNotification(text)
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    private fun getCurrentTime(): String {
        val sdf = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
        return sdf.format(java.util.Date())
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        Log.d(TAG, "=== onTaskRemoved: reiniciando servicio ===")

        val restartServiceIntent = Intent(applicationContext, LocationService::class.java)
        val pendingIntent = PendingIntent.getService(
            applicationContext, 1, restartServiceIntent,
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        alarmManager.set(
            android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP,
            android.os.SystemClock.elapsedRealtime() + 1000,
            pendingIntent
        )
    }

}