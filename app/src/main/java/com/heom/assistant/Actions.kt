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

data class ContactNumber(val name: String, val number: String, val label: String)

class Actions(private val ctx: Context) {
    private val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var torchId: String? = cm.cameraIdList.firstOrNull {
        val c = cm.getCameraCharacteristics(it)
        c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
            c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
    }


    fun findContactNumbers(query: String): List<ContactNumber> {
        if (ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return emptyList()
        val phone = android.provider.ContactsContract.CommonDataKinds.Phone
        val result = mutableListOf<ContactNumber>()
        ctx.contentResolver.query(
            phone.CONTENT_URI,
            arrayOf(phone.DISPLAY_NAME, phone.NUMBER, phone.TYPE, phone.LABEL),
            phone.DISPLAY_NAME + " LIKE ?",
            arrayOf("%" + query.trim() + "%"),
            phone.DISPLAY_NAME + " ASC"
        )?.use { cursor ->
            val nameCol = cursor.getColumnIndex(phone.DISPLAY_NAME)
            val numberCol = cursor.getColumnIndex(phone.NUMBER)
            val typeCol = cursor.getColumnIndex(phone.TYPE)
            val labelCol = cursor.getColumnIndex(phone.LABEL)
            while (cursor.moveToNext()) {
                val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                val number = if (numberCol >= 0) cursor.getString(numberCol).orEmpty() else ""
                val type = if (typeCol >= 0) cursor.getInt(typeCol) else 0
                val customLabel = if (labelCol >= 0) cursor.getString(labelCol) else null
                if (number.isNotBlank()) {
                    val label = phone.getTypeLabel(ctx.resources, type, customLabel).toString()
                    result.add(ContactNumber(name, number, label))
                }
            }
        }
        return result.distinctBy { it.number.filter { ch -> ch.isDigit() } }
    }

    fun openDialer(number: String): Boolean {
        if (number.isBlank()) return false
        return start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
    }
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
