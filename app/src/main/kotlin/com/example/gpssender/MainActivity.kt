package com.example.gpssender

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {

    private lateinit var btnStart: Button
    private lateinit var btnStop: Button
    private lateinit var tvStatus: TextView
    private lateinit var btnDiagnostic: Button
    private lateinit var tvDiagnostic: TextView
    private lateinit var btnXiaomiSettings: Button

    private val LOCATION_PERMISSION_REQ = 1000
    private val BACKGROUND_LOCATION_PERMISSION_REQ = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btnStart = findViewById(R.id.btnStart)
        btnStop = findViewById(R.id.btnStop)
        tvStatus = findViewById(R.id.tvStatus)

        btnDiagnostic = findViewById(R.id.btnDiagnostic)
        tvDiagnostic = findViewById(R.id.tvDiagnostic)

        checkServiceStatus()

        btnStart.setOnClickListener {
            checkPermissionsAndStart()
        }

        btnStop.setOnClickListener {
            stopServiceAndSaveState()
        }

        btnDiagnostic.setOnClickListener {
            showDiagnostic()
        }
    }

    override fun onResume() {
        super.onResume()
        checkServiceStatus()
    }

    private fun showDiagnostic() {
        val prefs = getSharedPreferences("prefs", Context.MODE_PRIVATE)
        val recorridoActivo = prefs.getBoolean("recorrido_activo", false)
        val ultimoInicioBoot = prefs.getLong("ultimo_inicio_boot", 0)
        val isServiceRunning = isServiceRunning(LocationService::class.java)

        val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
        val fechaUltimoInicio = if (ultimoInicioBoot > 0) {
            sdf.format(Date(ultimoInicioBoot))
        } else {
            "Nunca"
        }

        val fineLocation = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarseLocation = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        val backgroundLocation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        } else {
            PackageManager.PERMISSION_GRANTED
        }

        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        val isIgnoringBattery = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            powerManager.isIgnoringBatteryOptimizations(packageName)
        } else {
            true
        }

        val diagnostic = """
            === DIAGNÓSTICO ===
            
            Estado guardado: ${if (recorridoActivo) "✓ ACTIVO" else "✗ INACTIVO"}
            Servicio corriendo: ${if (isServiceRunning) "✓ SÍ" else "✗ NO"}
            
            Último inicio (boot): $fechaUltimoInicio
            
            PERMISOS:
            - Ubicación precisa: ${if (fineLocation == PackageManager.PERMISSION_GRANTED) "✓" else "✗"}
            - Ubicación aproximada: ${if (coarseLocation == PackageManager.PERMISSION_GRANTED) "✓" else "✗"}
            - Ubicación en segundo plano: ${if (backgroundLocation == PackageManager.PERMISSION_GRANTED) "✓" else "✗"}
            - Sin optimización batería: ${if (isIgnoringBattery) "✓" else "✗"}
            
            Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
            Fabricante: ${Build.MANUFACTURER}
            Modelo: ${Build.MODEL}
            
            ${if (recorridoActivo && !isServiceRunning) "⚠️ PROBLEMA: El servicio debería estar activo pero no lo está" else ""}
            
            ⚠️ IMPORTANTE XIAOMI:
            Si después de reiniciar no envía datos hasta que abres la app:
            1. Ve a Seguridad → Auto-inicio → Activa esta app
            2. Ve a Batería → Sin restricciones
            3. Usa el botón naranja "Configurar Auto-inicio"
        """.trimIndent()

        tvDiagnostic.text = diagnostic

        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText("Diagnóstico", diagnostic)
        clipboard.setPrimaryClip(clip)

        Toast.makeText(this, "Diagnóstico copiado al portapapeles", Toast.LENGTH_SHORT).show()
    }

    private fun checkServiceStatus() {
        val prefs = getSharedPreferences("prefs", Context.MODE_PRIVATE)
        val shouldBeTracking = prefs.getBoolean("recorrido_activo", false)
        val isServiceRunning = isServiceRunning(LocationService::class.java)

        if (shouldBeTracking && !isServiceRunning) {
            android.util.Log.d("MainActivity", "Servicio debería estar activo pero no lo está. Reiniciando...")
            restartService()
        }

        updateUI(isServiceRunning)
    }

    private fun isServiceRunning(serviceClass: Class<*>): Boolean {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        @Suppress("DEPRECATION")
        for (service in manager.getRunningServices(Int.MAX_VALUE)) {
            if (serviceClass.name == service.service.className) {
                return true
            }
        }
        return false
    }

    private fun updateUI(isTracking: Boolean) {
        if (isTracking) {
            btnStart.isEnabled = false
            btnStop.isEnabled = true
            tvStatus.text = "Recorrido en curso"
        } else {
            btnStart.isEnabled = true
            btnStop.isEnabled = false
            tvStatus.text = "Esperando iniciar recorrido"
        }
    }

    private fun restartService() {
        if (hasLocationPermissions()) {
            val intent = Intent(this, LocationService::class.java)
            ContextCompat.startForegroundService(this, intent)
            Toast.makeText(this, "Servicio reiniciado automáticamente", Toast.LENGTH_SHORT).show()
        } else {
            getSharedPreferences("prefs", Context.MODE_PRIVATE).edit()
                .putBoolean("recorrido_activo", false)
                .apply()
            updateUI(false)
            Toast.makeText(this, "No hay permisos, servicio detenido", Toast.LENGTH_LONG).show()
        }
    }

    private fun hasLocationPermissions(): Boolean {
        val fineLocation = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarseLocation = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fineLocation == PackageManager.PERMISSION_GRANTED &&
                coarseLocation == PackageManager.PERMISSION_GRANTED
    }

    private fun checkPermissionsAndStart() {
        val fineLocation = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarseLocation = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)

        if (fineLocation != PackageManager.PERMISSION_GRANTED || coarseLocation != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                LOCATION_PERMISSION_REQ
            )
        } else {
            checkBackgroundLocationPermission()
        }
    }

    private fun checkBackgroundLocationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val backgroundLocation = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            )

            if (backgroundLocation != PackageManager.PERMISSION_GRANTED) {
                AlertDialog.Builder(this)
                    .setTitle("Permiso de ubicación todo el tiempo")
                    .setMessage("Para que la app funcione correctamente después de reiniciar el teléfono y en segundo plano, necesita acceso a la ubicación TODO EL TIEMPO.\n\nEn la siguiente pantalla, selecciona 'Permitir todo el tiempo'.")
                    .setPositiveButton("Continuar") { _, _ ->
                        ActivityCompat.requestPermissions(
                            this,
                            arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                            BACKGROUND_LOCATION_PERMISSION_REQ
                        )
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            } else {
                checkBatteryOptimization()
            }
        } else {
            checkBatteryOptimization()
        }
    }

    private fun checkBatteryOptimization() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            val packageName = packageName

            if (!powerManager.isIgnoringBatteryOptimizations(packageName)) {
                AlertDialog.Builder(this)
                    .setTitle("Optimización de batería")
                    .setMessage("Para que la app funcione después de reiniciar, necesita desactivar la optimización de batería.\n\n¿Deseas configurarlo ahora?")
                    .setPositiveButton("Sí") { _, _ ->
                        try {
                            val intent = Intent().apply {
                                action = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                                data = Uri.parse("package:$packageName")
                            }
                            startActivity(intent)
                        } catch (e: Exception) {
                            Toast.makeText(
                                this,
                                "No se pudo abrir la configuración de batería",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        startServiceAndSaveState()
                    }
                    .setNegativeButton("Ahora no") { _, _ ->
                        Toast.makeText(
                            this,
                            "El servicio puede no funcionar después de reiniciar",
                            Toast.LENGTH_LONG
                        ).show()
                        startServiceAndSaveState()
                    }
                    .show()
            } else {
                startServiceAndSaveState()
            }
        } else {
            startServiceAndSaveState()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        when (requestCode) {
            LOCATION_PERMISSION_REQ -> {
                if (grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                    checkBackgroundLocationPermission()
                } else {
                    Toast.makeText(
                        this,
                        "Se necesitan permisos de ubicación para funcionar",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            BACKGROUND_LOCATION_PERMISSION_REQ -> {
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    checkBatteryOptimization()
                } else {
                    Toast.makeText(
                        this,
                        "Se necesita permiso 'Todo el tiempo' para funcionar después de reiniciar",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun startServiceAndSaveState() {
        getSharedPreferences("prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("recorrido_activo", true)
            .apply()

        val intent = Intent(this, LocationService::class.java)
        ContextCompat.startForegroundService(this, intent)

        updateUI(true)

        Toast.makeText(this, "Servicio iniciado", Toast.LENGTH_SHORT).show()
    }

    private fun stopServiceAndSaveState() {
        getSharedPreferences("prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("recorrido_activo", false)
            .apply()

        val intent = Intent(this, LocationService::class.java)
        stopService(intent)

        updateUI(false)

        Toast.makeText(this, "Servicio detenido", Toast.LENGTH_SHORT).show()
    }

    private fun openXiaomiAutoStartSettings() {
        try {
            val intent = Intent()
            intent.component = android.content.ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            )
            startActivity(intent)

            AlertDialog.Builder(this)
                .setTitle("Configuración Xiaomi")
                .setMessage("Encuentra la app 'GpsSender' en la lista y ACTIVA el interruptor de 'Auto-inicio'.\n\nEsto es NECESARIO para que funcione después de reiniciar.")
                .setPositiveButton("Entendido", null)
                .show()

        } catch (e: Exception) {
            try {
                val intent = Intent()
                intent.component = android.content.ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"
                )
                startActivity(intent)
            } catch (e2: Exception) {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                intent.data = Uri.parse("package:$packageName")
                startActivity(intent)

                Toast.makeText(
                    this,
                    "Busca 'Auto-inicio' o 'Autostart' y actívalo",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}