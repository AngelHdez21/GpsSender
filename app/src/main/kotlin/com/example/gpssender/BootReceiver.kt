package com.example.gpssender

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "BootReceiver"
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return

        val action = intent.action
        Log.d(TAG, "=== BOOT RECEIVER === Acción: $action")

        if (Intent.ACTION_BOOT_COMPLETED == action || Intent.ACTION_LOCKED_BOOT_COMPLETED == action) {
            val prefs = context.getSharedPreferences("gps_prefs", Context.MODE_PRIVATE)
            val recorridoActivo = prefs.getBoolean("recorrido_activo", false)

            Log.d(TAG, "Recorrido activo: $recorridoActivo")

            if (recorridoActivo) {
                try {
                    val serviceIntent = Intent(context, LocationService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        Log.d(TAG, "Iniciando servicio en modo foreground (Android O+)")
                        ContextCompat.startForegroundService(context, serviceIntent)
                    } else {
                        Log.d(TAG, "Iniciando servicio normal (pre-Oreo)")
                        context.startService(serviceIntent)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error al iniciar el servicio tras el reinicio", e)
                }
            } else {
                Log.d(TAG, "No se inicia el servicio: recorrido no activo")
            }
        }
    }
}
