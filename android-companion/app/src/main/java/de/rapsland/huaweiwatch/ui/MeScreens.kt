package de.rapsland.huaweiwatch.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.rapsland.huaweiwatch.BuildConfig
import de.rapsland.huaweiwatch.data.HubState
import de.rapsland.huaweiwatch.data.HubStore

@Composable
internal fun MeTab(hub: HubState, onOpen: (Screen) -> Unit) {
    val strings = LocalStrings.current
    val currentLang = AppLanguage.fromCode(hub.appLanguage)
    val langSubtitle = if (currentLang == AppLanguage.AUTO) {
        strings.languageSubtitleAuto
    } else {
        currentLang.nativeLabel
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "BeyondGlance Watch v${BuildConfig.VERSION_NAME}",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF9FAFB)
                )
                Text(
                    strings.privacyTagline,
                    fontSize = 13.sp,
                    color = Color(0xFF34D399)
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column {
                MenuRow(
                    icon = Icons.Default.Language,
                    title = strings.languageTitle,
                    subtitle = langSubtitle,
                    iconTint = Color(0xFF34D399),
                    onClick = { onOpen(Screen.LANGUAGE) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Terminal,
                    title = strings.logTitle,
                    subtitle = strings.logSubtitle,
                    iconTint = Color(0xFF38BDF8),
                    onClick = { onOpen(Screen.LOG) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Info,
                    title = strings.aboutTitle,
                    subtitle = strings.aboutSubtitle,
                    iconTint = Color(0xFF9CA3AF),
                    onClick = { onOpen(Screen.ABOUT) }
                )
            }
        }
    }
}

@Composable
internal fun LanguageScreen(hub: HubState, store: HubStore) {
    val current = AppLanguage.fromCode(hub.appLanguage)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column {
                AppLanguage.entries.forEachIndexed { idx, lang ->
                    if (idx > 0) {
                        HorizontalDivider(color = Color(0xFF1F2937))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { store.setAppLanguage(lang.code) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        RadioButton(
                            selected = current == lang,
                            onClick = { store.setAppLanguage(lang.code) }
                        )
                        Text(
                            text = lang.nativeLabel,
                            fontSize = 15.sp,
                            fontWeight = if (current == lang) FontWeight.SemiBold else FontWeight.Normal,
                            color = Color(0xFFF9FAFB)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AboutScreen() {
    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "BeyondGlance Watch v${BuildConfig.VERSION_NAME}",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF38BDF8)
                )
                Text(
                    strings.privacyTagline,
                    fontSize = 13.sp,
                    color = Color(0xFF34D399)
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                Text("• Direct BLE/SPP Pairing (HiChainLite / 0xFE86)", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                Text("• Steps, HR, SpO2, Skin Temp, Stress & TruSleep (0x07/0x20/0x2C)", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                Text("• Workouts (0x17), Alarms (0x08), Contacts (0x03), DND, Find Device (0x0B), Music (0x25/0x28)", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                Text("• Weather (0x0F/0x01, 0x18/0x07, 0x0F/0x08 24h/8d · Open-Meteo)", fontSize = 13.sp, color = Color(0xFFFBBF24))
                Text("• Separate Watch Apps: Libre & Marstek via P2P (0x34)", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                Text("• Languages: Auto, EN, DE, FR, TR, ES, ZH", fontSize = 13.sp, color = Color(0xFFD1D5DB))
            }
        }
    }
}
