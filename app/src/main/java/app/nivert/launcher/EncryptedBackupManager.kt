package app.nivert.launcher

import android.util.Log
import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

sealed interface BackupImportResult {
    data class Success(val state: LauncherState, val restoredAssetsCount: Int) : BackupImportResult
    data object PasswordRequired : BackupImportResult
    data object WrongPassword : BackupImportResult
    data object InvalidFile : BackupImportResult
}

object EncryptedBackupManager {
    fun isEncryptedContainer(bytes: ByteArray): Boolean = BackupCrypto.isEncryptedContainer(bytes)

    private fun isZipContainer(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()

    fun createBackupBytes(
        context: Context,
        state: LauncherState,
        password: String
    ): ByteArray {
        val zipBytes = buildZipArchive(context, state)
        val cleanPwd = password.trim()
        if (cleanPwd.isEmpty()) return zipBytes
        return BackupCrypto.encrypt(zipBytes, cleanPwd)
    }

    private fun buildZipArchive(context: Context, state: LauncherState): ByteArray {
        val baos = ByteArrayOutputStream()
        val appFilesDir = context.applicationContext.filesDir
        val customIconsDir = File(appFilesDir, "custom_icons")
        val photoWidgetDir = File(appFilesDir, "photo_widget")

        ZipOutputStream(baos).use { zos ->
            val stateJson = TileStorage.exportBackupJson(state, includeCustomFiles = true)
            zos.putNextEntry(ZipEntry("state.json"))
            zos.write(stateJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            val iconFiles = state.appCustomizations.values
                .mapNotNull { it.customIconFileName?.takeIf { n -> n.isNotBlank() } }
                .distinct()
            for (name in iconFiles) {
                val safeName = File(name).name
                val f = File(customIconsDir, safeName)
                if (f.exists() && f.isFile) {
                    zos.putNextEntry(ZipEntry("custom_icons/$safeName"))
                    zos.write(f.readBytes())
                    zos.closeEntry()
                }
            }

            val photoFiles = state.settings.photoWidgetFiles
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            var photoBytes = 0L
            for (name in photoFiles) {
                val safeName = File(name).name
                val f = File(photoWidgetDir, safeName)
                if (f.exists() && f.isFile) {
                    // Album może mieć setki zdjęć, a kopia musi się dać wczytać.
                    photoBytes += f.length()
                    if (photoBytes > BackupLimits.MAX_PHOTO_BYTES) break
                    zos.putNextEntry(ZipEntry("photo_widget/$safeName"))
                    zos.write(f.readBytes())
                    zos.closeEntry()
                }
            }

        }
        return baos.toByteArray()
    }

    fun importBackupBytes(
        context: Context,
        rawBytes: ByteArray,
        password: String?,
        installedApps: List<AppInfo>
    ): BackupImportResult {
        if (rawBytes.isEmpty()) return BackupImportResult.InvalidFile

        if (isEncryptedContainer(rawBytes)) {
            val cleanPwd = password?.trim().orEmpty()
            if (cleanPwd.isEmpty()) return BackupImportResult.PasswordRequired
            val decrypted = BackupCrypto.decryptOrNull(rawBytes, cleanPwd)
                ?: return BackupImportResult.WrongPassword
            return importZipPayload(context, decrypted, installedApps)
        }

        if (isZipContainer(rawBytes)) {
            return importZipPayload(context, rawBytes, installedApps)
        }

        val text = try {
            rawBytes.toString(Charsets.UTF_8)
        } catch (e: Exception) {
            Log.w("Nivert/Backup", "importBackupBytes: błąd pominięty", e)
            return BackupImportResult.InvalidFile
        }
        val restored = TileStorage.importBackupJson(text, installedApps)
            ?: return BackupImportResult.InvalidFile
        return BackupImportResult.Success(restored, restoredAssetsCount = 0)
    }

    /** Sama nazwa pliku, bez katalogów. Null, gdy to nie jest nazwa pliku. */
    @VisibleForTesting
    internal fun safeName(path: String): String? = File(path).name.takeUnless { it.isBlank() || it == "." || it == ".." }

    private fun importZipPayload(
        context: Context,
        zipBytes: ByteArray,
        installedApps: List<AppInfo>
    ): BackupImportResult {
        val appFilesDir = context.applicationContext.filesDir
        val customIconsDir = File(appFilesDir, "custom_icons").apply { mkdirs() }
        val photoWidgetDir = File(appFilesDir, "photo_widget").apply { mkdirs() }

        var stateJson: String? = null
        val extractedIcons = mutableMapOf<String, ByteArray>()
        val extractedPhotos = mutableMapOf<String, ByteArray>()

        var entriesSeen = 0
        var totalUnpacked = 0L
        try {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    entriesSeen++
                    if (entriesSeen > BackupLimits.MAX_ENTRIES) {
                        Log.w("Nivert/Backup", "Kopia ma za dużo plików (> ${BackupLimits.MAX_ENTRIES}) — odrzucona")
                        return BackupImportResult.InvalidFile
                    }
                    if (!entry.isDirectory) {
                        val name = entry.name
                        val remaining = BackupLimits.MAX_TOTAL_UNPACKED_BYTES - totalUnpacked
                        val data = BackupLimits.readLimited(zis, minOf(BackupLimits.MAX_ENTRY_BYTES, remaining))
                        if (data == null) {
                            Log.w("Nivert/Backup", "Plik '$name' w kopii przekracza limit rozmiaru — kopia odrzucona")
                            return BackupImportResult.InvalidFile
                        }
                        totalUnpacked += data.size
                        when {
                            name == "state.json" -> stateJson = data.toString(Charsets.UTF_8)
                            name.startsWith("custom_icons/") -> {
                                safeName(name.removePrefix("custom_icons/"))?.let { extractedIcons[it] = data }
                            }
                            name.startsWith("photo_widget/") -> {
                                safeName(name.removePrefix("photo_widget/"))?.let { extractedPhotos[it] = data }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } catch (e: Exception) {
            Log.w("Nivert/Backup", "importZipPayload: błąd pominięty", e)
            return BackupImportResult.InvalidFile
        }

        val jsonText = stateJson ?: return BackupImportResult.InvalidFile
        val restored = TileStorage.importBackupJson(jsonText, installedApps)
            ?: return BackupImportResult.InvalidFile

        var assetsRestored = 0
        for ((name, data) in extractedIcons) {
            try {
                File(customIconsDir, name).writeBytes(data)
                assetsRestored++
            } catch (e: Exception) {
                Log.w("Nivert/Backup", "importZipPayload: błąd pominięty", e)
            }
        }
        for ((name, data) in extractedPhotos) {
            try {
                File(photoWidgetDir, name).writeBytes(data)
                assetsRestored++
            } catch (e: Exception) {
                Log.w("Nivert/Backup", "importZipPayload: błąd pominięty", e)
            }
        }
        val album = PhotoWidgetHub.existing(context, restored.settings.photoWidgetFiles)
        return BackupImportResult.Success(
            restored.copy(settings = restored.settings.copy(photoWidgetFiles = album)),
            restoredAssetsCount = assetsRestored
        )
    }
}

@Composable
fun BackupPasswordDialog(
    isExport: Boolean,
    errorMessage: String? = null,
    /** Trwa odszyfrowywanie. Przy mocnym kluczu to na słabszym telefonie parę sekund. */
    isBusy: Boolean = false,
    settings: LauncherSettings,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val surface = rememberWindowSurface(settings, densityBoost = 0.08f)

    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    WindowFrame(onDismiss, PaddingValues(horizontal = 20.dp), aboveKeyboard = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowGlass(28.dp, settings, surface)
                .keepsTaps()
                .padding(20.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isExport) str(R.string.full_backup_nivertbackup) else str(R.string.decrypt_backup),
                    color = LiquidColors.Ink,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
                CloseCircle(onDismiss, size = 28.dp, icon = 12.dp)
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (isExport) {
                    str(R.string.packs_your_layout_dock_profiles_custom)
                } else {
                    str(R.string.this_nivertbackup_file_is_encrypted_with)
                },
                color = LiquidColors.ink(alpha = 0.68f),
                fontSize = 12.sp
            )

            Spacer(modifier = Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LiquidColors.ink(alpha = 0.12f))
                    .border(1.dp, LiquidColors.inkLine(alpha = 0.36f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 11.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (password.isEmpty()) {
                        Text(
                            text = if (isExport) str(R.string.aes_256_password_optional) else str(R.string.enter_password),
                            color = LiquidColors.ink(alpha = 0.45f),
                            fontSize = 13.sp
                        )
                    }
                    BasicTextField(
                        value = password,
                        onValueChange = { password = it },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        textStyle = TextStyle(color = LiquidColors.Ink, fontSize = 14.sp),
                        cursorBrush = SolidColor(LiquidColors.Ink),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Box(
                    modifier = Modifier
                        .clickable { showPassword = !showPassword }
                        .padding(start = 8.dp)
                ) {
                    LiquidIcon(
                        kind = if (showPassword) LiquidIconKind.EYE_OFF else LiquidIconKind.EYE_OPEN,
                        size = 16.dp,
                        tint = LiquidColors.ink(alpha = 0.85f)
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = errorMessage,
                    color = LiquidColors.adapt(Color(0xFFFF8F9B), LiquidColors.DangerLight),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LiquidColors.ink(alpha = 0.24f))
                    .border(1.1.dp, LiquidColors.inkLine(alpha = 0.65f), RoundedCornerShape(16.dp))
                    .clickable(enabled = !isBusy) {
                        if (isExport || password.isNotBlank()) {
                            onConfirm(password)
                        }
                    }
                    .padding(vertical = 12.dp)
            ) {
                Text(
                    text = when {
                        isBusy -> str(R.string.decrypting)
                        isExport && password.isBlank() -> str(R.string.save_without_password_nivertbackup)
                        isExport -> str(R.string.encrypt_with_aes_256_and_save)
                        else -> str(R.string.decrypt_and_restore)
                    },
                    color = LiquidColors.Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
