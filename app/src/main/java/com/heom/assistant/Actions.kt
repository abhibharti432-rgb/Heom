package com.heom.assistant

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class Actions(private val ctx: Context) {
    private val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var torchId: String? = cm.cameraIdList.firstOrNull {
        val c = cm.getCameraCharacteristics(it)
        c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
            c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
    }

    fun callMummy(): Boolean { if (ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false; for (n in listOf("mummy", "mammy", "mom", "मम्मी", "माँ")) { ctx.contentResolver.query(android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER), android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?", arrayOf("%" + n + "%"), null)?.use { if (it.moveToFirst()) return start(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(it.getString(0))))) } }; return false }
    private fun start(i: Intent): Boolean = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(i); true
    } catch (e: Exception) { false }

    fun torch(on: Boolean): Boolean {
        val id = torchId ?: return false
        return try { cm.setTorchMode(id, on); true } catch (e: Exception) { false }
    }

    fun camera() = start(Intent(MediaStore.ACTION_IMAGE_CAPTURE))
    fun gallery() = start(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY))
        || start(Intent(Intent.ACTION_VIEW, MediaStore.Images.Media.EXTERNAL_CONTENT_URI))
    fun settings() = start(Intent(Settings.ACTION_SETTINGS))
    fun contacts() = start(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CONTACTS)) || start(Intent(Intent.ACTION_VIEW, android.provider.ContactsContract.Contacts.CONTENT_URI))
    fun openPackage(pkg: String): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return start(i)
    }
    fun youtubeSearch(query: String): Boolean {
        val url = "https://www.youtube.com/results?search_query=" + Uri.encode(query)
        return start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    fun youtube() = openPackage("com.google.android.youtube") ||
        start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com")))
    fun whatsapp() = openPackage("com.whatsapp")

    fun openAppByName(name: String): Boolean {
        val pm = ctx.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val hit = pm.queryIntentActivities(q, 0).firstOrNull {
            it.loadLabel(pm).toString().lowercase().let { l -> l.contains(name) || name.contains(l) }
        } ?: return false
        return openPackage(hit.activityInfo.packageName)
    }

    fun volume(up: Boolean) {
        am.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI
        )
    }

    fun setAlarm(hour: Int, minute: Int) = start(
        Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
    )

    fun timeText(): String = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date())
    fun dateText(): String = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.ENGLISH).format(Calendar.getInstance().time)
}
