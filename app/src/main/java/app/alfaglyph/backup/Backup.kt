package app.alfaglyph.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor
import app.alfaglyph.settings.Prefs
import app.alfaglyph.theme.Theme
import java.io.File

/**
 * Android's own backup (to the user's Google account, or to a new phone by cable or
 * Wi-Fi): the keyboard sends nothing itself and has no network permission, Android does it.
 *
 * Off unless the user turns it on in the settings. Even then, to the cloud only when
 * Android encrypts the backup on the phone with the screen lock (PIN, pattern or
 * password): Google cannot read it, and restoring on a new phone asks for the old
 * phone's lock. Without a screen lock nothing goes to the cloud. Only the settings,
 * imported themes, text shortcuts and what the keyboard learned; nothing else.
 */
class Backup : BackupAgent() {

    override fun onFullBackup(data: FullBackupDataOutput) {
        val debug = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        val toNewPhone = data.transportFlags and FLAG_DEVICE_TO_DEVICE_TRANSFER != 0
        // Test builds also take the "fake encryption" of Android's local test transport
        // (bmgr, backup_local_transport_parameters fake_encryption_flag=true): bit 31.
        val encrypted = data.transportFlags and FLAG_CLIENT_SIDE_ENCRYPTION_ENABLED != 0 ||
            debug && data.transportFlags and FAKE_ENCRYPTION != 0
        if (debug) android.util.Log.i("AlfaglyphBackup", "on=${Prefs(this).backup} flags=${data.transportFlags} newPhone=$toNewPhone encrypted=$encrypted")
        if (!Prefs(this).backup) return
        if (!toNewPhone && !encrypted) return
        val de = createDeviceProtectedStorageContext()
        val files = listOf(
            File(de.dataDir, "shared_prefs/settings.xml"),
            File(filesDir, "learned.txt"),
            File(filesDir, "shortcuts.txt"),
        ) + (Theme.userDir(this).walkTopDown().filter { it.isFile }.toList())
        for (f in files) if (f.isFile) fullBackupFile(f, data)
    }

    private companion object {
        /** BackupAgent.FLAG_FAKE_CLIENT_SIDE_ENCRYPTION_ENABLED, hidden in the SDK. */
        const val FAKE_ENCRYPTION = 1 shl 31
    }

    /**
     * After Android put the backup back (when the app is installed on a new phone): the welcome
     * shows again, since the keyboard must still be turned on there, and says what came back.
     */
    override fun onRestoreFinished() {
        val prefs = Prefs(this)
        prefs.welcomed = false
        prefs.restored = true
    }

    // Key-value backup is not used: everything goes through the full backup above.
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) {}
    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) {}
}
