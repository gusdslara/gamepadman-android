package com.gamepadman.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.gamepadman.layout.Store
import java.io.File
import java.util.UUID
import kotlin.math.max

/** Images the user picked for buttons: small PNG copies inside the app, so the original can be deleted. */
object IconStore {
    private const val MAX_SIDE = 288
    private val cache = HashMap<String, Bitmap?>()
    private lateinit var dir: File

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "icons").apply { mkdirs() }
        // Images left behind by cancelled edits and deleted profiles.
        val used = Store.usedImages()
        dir.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
    }

    fun bitmap(file: String): Bitmap? = cache.getOrPut(file) {
        val f = File(dir, File(file).name)
        if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    }

    /** Copies [uri] scaled down (transparency kept) and returns the file name. */
    fun import(ctx: Context, uri: Uri): String {
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val side = max(info.size.width, info.size.height)
            if (side > MAX_SIDE) {
                d.setTargetSize(
                    (info.size.width * MAX_SIDE / side).coerceAtLeast(1), (info.size.height * MAX_SIDE / side).coerceAtLeast(1),
                )
            }
        }
        val name = "${UUID.randomUUID()}.png"
        File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        cache[name] = bmp
        return name
    }
}

/** Invisible activity that opens the system image picker; also usable from the overlay (a service has no results). */
class IconPickActivity : ComponentActivity() {
    private val photo = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { done(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        try {
            photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "This device has no image picker", Toast.LENGTH_LONG).show()
            done(null)
        }
    }

    private fun done(uri: Uri?) {
        val name = uri?.let {
            runCatching { IconStore.import(this, it) }.getOrElse {
                Toast.makeText(this, "Could not read this image", Toast.LENGTH_LONG).show(); null
            }
        }
        finish()
        deliver(name)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) deliver(null) // closed without a choice
    }

    companion object {
        private var callback: ((String?) -> Unit)? = null

        private fun deliver(name: String?) { val c = callback; callback = null; c?.invoke(name) }

        fun pick(ctx: Context, onResult: (String?) -> Unit) {
            callback = onResult
            val i = Intent(ctx, IconPickActivity::class.java)
            if (ctx !is Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { ctx.startActivity(i) } catch (_: Throwable) { deliver(null) }
        }
    }
}
