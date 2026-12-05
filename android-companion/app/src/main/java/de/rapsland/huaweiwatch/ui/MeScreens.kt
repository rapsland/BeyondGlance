package de.rapsland.huaweiwatch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.rapsland.huaweiwatch.BuildConfig

@Composable
internal fun MeTab(onOpen: (Screen) -> Unit) {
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
                    "Kein Konto · Keine Werbung · Daten bleiben auf dem Gerät",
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
                    icon = Icons.Default.Terminal,
                    title = "Protokoll",
                    subtitle = "BLE- & P2P-Diagnoseprotokoll",
                    iconTint = Color(0xFF38BDF8),
                    onClick = { onOpen(Screen.LOG) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Info,
                    title = "Über",
                    subtitle = "Funktionen & Datenquellen",
                    iconTint = Color(0xFF9CA3AF),
                    onClick = { onOpen(Screen.ABOUT) }
                )
            }
        }
    }
}

@Composable
internal fun AboutScreen() {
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
                    "Eigenständiger Companion für die Huawei Watch GT 2 Pro ohne Huawei-Konto und ohne Werbung.",
                    fontSize = 13.sp,
                    color = Color(0xFFD1D5DB)
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                Text("Enthaltene Funktionen:", fontWeight = FontWeight.SemiBold, color = Color(0xFFF9FAFB))
                Text("• Direkte BLE-Kopplung (HiChainLite / 0xFE86)", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                Text("• Aktivität, Puls/Ruhepuls, SpO2, Hauttemp., Stress & TruSleep (0x07/0x20/0x2C)", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                Text("• Trainings-Übersicht & Detailansicht (0x17)", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                Text("• App-Benachrichtigungen + Schnellantworten (0x02)", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                Text("• Wecker (0x08), Kontakte (0x03), DND/Gesten, Gerät suchen (0x0B) & Musik (0x25/0x28)", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                Text("• Glukose (LibreGlance / xDrip) & Energie (MarstekBeyond) per P2P (0x34)", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                Text("• App- & Watchface-Manager (.bin / .hwt / 0x27)", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                Text("• Wetter mit GPS & Open-Meteo (0x0F, kostenlos & ohne Konto)", fontSize = 13.sp, color = Color(0xFFFBBF24))
            }
        }
    }
}
