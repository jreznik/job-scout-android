package cz.jobscout.app.domain.background

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

enum class OemVendor(
    val displayName: String,
    val stepsCz: List<String>
) {
    SAMSUNG(
        displayName = "Samsung (One UI)",
        stepsCz = listOf(
            "Otevřete Nastavení → Aplikace → JobScout → Baterie → zvolte „Neomezeno“.",
            "V Nastavení → Péče o baterii a zařízení → Baterie → Limity používání na pozadí přidejte JobScout mezi „Nikdy neuspávat“.",
            "Ponechte zapnutá oznámení pro JobScout."
        )
    ),
    XIAOMI(
        displayName = "Xiaomi / Redmi / POCO (MIUI / HyperOS)",
        stepsCz = listOf(
            "Otevřete Nastavení → Aplikace → Spravovat aplikace → JobScout → zapněte „Automatické spuštění“ (Autostart).",
            "V části „Spořič baterie“ zvolte „Žádná omezení“.",
            "V přehledu nedávných aplikací můžete JobScout dlouhým podržením zamknout ikonou zámku."
        )
    ),
    MOTOROLA(
        displayName = "Motorola",
        stepsCz = listOf(
            "Otevřete Nastavení → Aplikace → JobScout → Baterie → zvolte „Neomezeno“.",
            "V Nastavení → Baterie → Adaptivní baterie ověřte, že JobScout není omezený na pozadí."
        )
    ),
    GENERIC(
        displayName = "Android (obecný postup)",
        stepsCz = listOf(
            "Otevřete Nastavení → Aplikace → JobScout → Baterie → zvolte „Neomezeno“ (nebo „Neoptimalizovat“).",
            "Ověřte, že jsou povolena oznámení pro aplikaci JobScout."
        )
    );

    companion object {
        fun detect(manufacturer: String = Build.MANUFACTURER.orEmpty()): OemVendor {
            val m = manufacturer.trim().lowercase()
            return when {
                m.contains("samsung") -> SAMSUNG
                m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> XIAOMI
                m.contains("motorola") || m.contains("moto") -> MOTOROLA
                else -> GENERIC
            }
        }
    }
}

data class BackgroundHealthStatus(
    val vendor: OemVendor,
    val batteryUnrestricted: Boolean,
    val workManagerScheduled: Boolean,
    val lastBackgroundRunAt: Long,
    val lastBackgroundRunStatus: String
) {
    val isHealthy: Boolean get() = batteryUnrestricted && workManagerScheduled
}

object OemBackgroundGuide {
    fun isIgnoringBatteryOptimizations(context: Context): Boolean = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)

    fun batteryOptimizationIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:" + context.packageName)
        }

    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:" + context.packageName)
        }
}
