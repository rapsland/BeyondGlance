package de.rapsland.huaweiwatch.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.text.Collator
import java.util.Locale

object NotificationDefaults {
    val DEFAULT_ALLOWED_PACKAGES: Set<String> = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.thoughtcrime.securesms",
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.samsung.android.messaging",
        "com.google.android.gm",
        "com.microsoft.office.outlook",
        "com.android.email",
        "com.huawei.email",
        "com.hihonor.email",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.samsung.android.incallui",
        "com.android.calendar",
        "com.google.android.calendar",
        "com.samsung.android.calendar"
    )

    fun isEnabled(pkg: String, overrides: Map<String, Boolean>): Boolean =
        overrides[pkg] ?: (pkg in DEFAULT_ALLOWED_PACKAGES)
}

data class NotificationAppEntry(
    val packageName: String,
    val label: String
)

object NotificationAppRepository {
    private const val HUAWEI_HEALTH_PACKAGE = "com.huawei.health"

    /** Must be called from Dispatchers.IO. */
    fun load(context: Context, extraPackages: Collection<String>): List<NotificationAppEntry> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val byPackage = LinkedHashMap<String, NotificationAppEntry>()

        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }
        }.getOrDefault(emptyList())

        for (info in resolved) {
            val activityInfo = info.activityInfo ?: continue
            val pkg = activityInfo.packageName ?: continue
            if (pkg == selfPkg || pkg == HUAWEI_HEALTH_PACKAGE || byPackage.containsKey(pkg)) continue
            val label = runCatching { info.loadLabel(pm)?.toString()?.trim() }
                .getOrNull()
                ?.ifBlank { null }
                ?: pkg.substringAfterLast('.')
            byPackage[pkg] = NotificationAppEntry(packageName = pkg, label = label)
        }

        val candidates = LinkedHashSet<String>()
        candidates.addAll(extraPackages)
        candidates.addAll(NotificationDefaults.DEFAULT_ALLOWED_PACKAGES)

        for (pkg in candidates) {
            if (pkg.isBlank() || pkg == selfPkg || pkg == HUAWEI_HEALTH_PACKAGE || byPackage.containsKey(pkg)) continue
            val appInfo = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkg, 0)
                }
            }.getOrNull() ?: continue
            val label = runCatching { pm.getApplicationLabel(appInfo).toString().trim() }
                .getOrNull()
                ?.ifBlank { null }
                ?: pkg.substringAfterLast('.')
            byPackage[pkg] = NotificationAppEntry(packageName = pkg, label = label)
        }

        val collator = Collator.getInstance(Locale.GERMANY).apply {
            strength = Collator.SECONDARY
        }
        return byPackage.values.sortedWith { a, b ->
            val cmp = collator.compare(a.label, b.label)
            if (cmp != 0) cmp else a.packageName.compareTo(b.packageName)
        }
    }
}
