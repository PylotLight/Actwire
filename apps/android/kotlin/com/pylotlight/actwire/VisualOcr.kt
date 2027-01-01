package com.pylotlight.actwire

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.LinearLayout
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal object VisualOcrSettings {
    fun enabled(context: Context) = context.getSharedPreferences("visual_ocr", Context.MODE_PRIVATE).getBoolean("enabled", false)
    fun addTo(body: LinearLayout) {
        val c = body.context
        RubyUi.section(body, "Visual assistance")
        val card = RubyUi.card(c)
        RubyUi.add(card, RubyUi.text(c, "Screen OCR · local", 16, RubyUi.ink, true))
        RubyUi.add(card, RubyUi.text(c, "Use printed screen text when an app exposes no matching accessibility control. Visible OCR status; screenshots never saved or uploaded. Android 14+; pixel actions require review.", 13, RubyUi.secondary), 8)
        val button = RubyUi.button(c, if (enabled(c)) "Screen OCR · On" else "Screen OCR · Off")
        RubyUi.add(card, button, 12)
        button.isEnabled = Build.VERSION.SDK_INT >= 34
        button.setOnClickListener {
            val enable = !enabled(c)
            if (enable) android.app.AlertDialog.Builder(c)
                .setTitle("Enable local screen OCR?")
                .setMessage("Actwire may examine the active app window when you say scan screen or an explicit spoken click has no accessibility match. Protected windows are excluded. Images and OCR text stay in memory.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Enable") { _, _ ->
                    c.getSharedPreferences("visual_ocr", Context.MODE_PRIVATE).edit().putBoolean("enabled", true).apply()
                    button.text = "Screen OCR · On"
                }.show()
            else {
                c.getSharedPreferences("visual_ocr", Context.MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                button.text = "Screen OCR · Off"
            }
        }
        RubyUi.add(body, card, 8)
    }
}
internal data class OcrWindow(val pkg: String, val id: Int, val bounds: OcrBounds,
                              val chatRows: List<OcrBounds> = emptyList())
internal data class OcrSnapshot(val window: OcrWindow, val lines: List<OcrLine>, val expires: Long)
internal data class OcrSelection(val snapshot: OcrSnapshot, val line: OcrLine)
internal class OcrRequest {
    private val cancelled = AtomicBoolean(false)
    fun cancel() { cancelled.set(true) }
    fun active() = !cancelled.get()
}

/** Tesseract4Android is a licensed ARM64 interim recognizer; Blood still supplies
 * action selection and ranking. This object never sees PCM or persists pixels. */
internal object VisualOcr {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private const val modelHash = "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"

    @Suppress("DEPRECATION")
    fun window(service: ActwireAccessibilityService): OcrWindow? {
        if (Build.VERSION.SDK_INT < 34 || !VisualOcrSettings.enabled(service) ||
            ActwireAccessibilityService.current !== service || service.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false)
            return null
        val windows = service.windows ?: return null
        try {
            // IME, PIP, system dialogs, split/multiple active applications are not supported.
            if (windows.any { it.isFocused && it.type != AccessibilityWindowInfo.TYPE_APPLICATION }) return null
            if (windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }) return null
            val app = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive && it.isFocused && !it.isInPictureInPictureMode }.singleOrNull() ?: return null
            val root = app.root ?: return null
            try {
                val pkg = root.packageName?.toString() ?: return null
                if (pkg == service.packageName || EverydayPolicy.blockedPackage(pkg)) return null
                val b = Rect()
                app.getBoundsInScreen(b)
                val telegram = TelegramLabels.supported(pkg)
                val rows = mutableSetOf<OcrBounds>()
                var forum = false
                var count=0
                fun inspect(node: AccessibilityNodeInfo, depth:Int): Boolean {
                    if (++count>4096 || depth>48 || node.packageName?.toString()!=pkg) return false
                    // Check sensitive fields before collecting any row geometry.
                    if (node.isPassword || node.isEditable && (EverydayPolicy.sensitiveField(node.viewIdResourceName.orEmpty()) ||
                        EverydayPolicy.sensitiveField(node.hintText?.toString().orEmpty()))) return false
                    if (telegram && node.isVisibleToUser && !node.isEditable && service.telegramRow(node, pkg)) {
                        if (TelegramLabels.topic(node.contentDescription)) forum = true
                        val rect = Rect()
                        node.getBoundsInScreen(rect)
                        rows.add(OcrBounds(rect.left - b.left, rect.top - b.top, rect.right - b.left, rect.bottom - b.top))
                    }
                    for (i in 0 until node.childCount) {
                        val child=node.getChild(i) ?: return false
                        try { if (!inspect(child,depth+1)) return false } finally { child.recycle() }
                    }
                    return true
                }
                if (!inspect(root,0)) return null
                if (b.width() !in 2..4096 || b.height() !in 2..4096 || b.width().toLong()*b.height()>8_000_000L) return null
                return OcrWindow(pkg, app.id, OcrBounds(b.left,b.top,b.right,b.bottom),
                    if (forum) emptyList() else rows.sortedBy { it.top })
            } finally { root.recycle() }
        } finally { windows.forEach { it.recycle() } }
    }

    private fun model(context: Context): String {
        val dir = File(context.noBackupFilesDir,"ocr-model")
        val td = File(dir,"tessdata")
        check(td.exists() || td.mkdirs())
        val file=File(td,"eng.traineddata")
        fun digest(f:File):String { val md=MessageDigest.getInstance("SHA-256"); f.inputStream().use { input ->
            val b=ByteArray(65536); while (true) { val n=input.read(b); if(n<0) break; md.update(b,0,n) }
        }; return md.digest().joinToString("") { "%02x".format(it) } }
        if (!file.isFile || digest(file)!=modelHash) {
            val tmp=File(td,"eng.partial")
            context.assets.open("actwire-ocr/tessdata/eng.traineddata").use { a -> tmp.outputStream().use { a.copyTo(it) } }
            check(digest(tmp)==modelHash)
            check(tmp.renameTo(file))
        }
        return dir.absolutePath
    }

    private fun darkBackground(bitmap: Bitmap): Boolean {
        var dark = 0
        for (y in 0..8) for (x in 0..8) {
            val pixel = bitmap.getPixel(bitmap.width * (2*x + 1) / 18, bitmap.height * (2*y + 1) / 18)
            if (Color.luminance(pixel) < .2f) dark++
        }
        return dark > 40
    }

    private fun recognize(service: ActwireAccessibilityService, bitmap: Bitmap, request: OcrRequest, target: OcrWindow): List<OcrLine> {
        val originalW=bitmap.width; val originalH=bitmap.height
        val ratio=minOf(1f,1920f/maxOf(originalW,originalH))
        val telegram = TelegramLabels.supported(target.pkg)
        val w = (originalW * ratio).toInt().coerceAtLeast(1)
        val h = (originalH * ratio).toInt().coerceAtLeast(1)
        // Convert light type on a dark background to dark type before segmentation.
        val image = if (telegram && darkBackground(bitmap)) {
            val invert = android.graphics.ColorMatrixColorFilter(floatArrayOf(
                -1f,0f,0f,0f,255f, 0f,-1f,0f,0f,255f, 0f,0f,-1f,0f,255f, 0f,0f,0f,1f,0f
            ))
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                Canvas(it).drawBitmap(bitmap, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = invert })
            }
        } else if (ratio < 1f) Bitmap.createScaledBitmap(bitmap, w, h, true) else bitmap
        try {
            if (!request.active()) return emptyList()
            val tess=TessBaseAPI()
            try {
                check(tess.init(model(service),"eng"))
                tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
                tess.setImage(image)
                // Run the real model. The temporary String is never retained or logged.
                tess.getUTF8Text()
                val it=tess.getResultIterator() ?: return emptyList()
                try {
                    it.begin()
                    val level=TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
                    val lines=mutableListOf<OcrLine>()
                    do {
                        if (!request.active()) return emptyList()
                        val text=it.getUTF8Text(level)?.trim().orEmpty()
                        if (text.length > 200) return emptyList()
                        val box=it.getBoundingBox(level)
                        if (box != null && box.size==4 && text.isNotBlank()) {
                            val b=OcrBounds(box[0],box[1],box[2],box[3]).scale(image.width,image.height,originalW,originalH)
                            lines.add(OcrLine(text.take(200), b,it.confidence(level).toInt()))
                        }
                    } while(lines.size<200 && it.next(level))
                    if (lines.size >= 200) return emptyList()
                    return if (telegram) VisualOcrPolicy.telegramCandidates(lines, originalW, originalH, target.chatRows)
                        else VisualOcrPolicy.candidates(lines, originalW, originalH)
                } finally { it.delete() }
            } finally { tess.recycle() }
        } finally { if(image!==bitmap) image.recycle() }
    }

    /** Main-thread callback returns null on unsupported/changed/protected windows. */
    fun scan(service: ActwireAccessibilityService, request: OcrRequest, result: (OcrSnapshot?) -> Unit) {
        val target=window(service)
        if(target==null || !request.active() || Build.VERSION.SDK_INT<34) { result(null); return }
        val started=SystemClock.elapsedRealtime()
        try {
            service.takeScreenshotOfWindow(target.id,service.mainExecutor,object: AccessibilityService.TakeScreenshotCallback {
                override fun onFailure(errorCode:Int) {
                    if(request.active()) { Diagnostics.record(service,"OCR screenshot unavailable • code=$errorCode"); result(null) }
                }
                override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                    val buffer=screenshot.hardwareBuffer
                    val copy= try {
                        if (!request.active() || window(service)!=target) null
                        else {
                            val wrapped=Bitmap.wrapHardwareBuffer(buffer,screenshot.colorSpace)
                            try { wrapped?.copy(Bitmap.Config.ARGB_8888,false) } finally { wrapped?.recycle() }
                        }
                    } catch (_:Exception) { null } finally { buffer.close() }
                    if(copy==null) { if(request.active()) result(null); return }
                    if(copy.width!=target.bounds.width || copy.height!=target.bounds.height) {
                        copy.recycle(); if(request.active()) result(null); return
                    }
                    worker.execute {
                        val lines=try { recognize(service,copy,request,target) } catch(_:Exception){null} catch(_:LinkageError){null} finally { copy.recycle() }
                        main.post {
                            if(request.active()) {
                                if(lines==null || window(service)!=target) result(null)
                                else {
                                    Diagnostics.record(service,"OCR finished • candidates=${lines.size} • ms=${SystemClock.elapsedRealtime()-started}")
                                    result(OcrSnapshot(target,lines,SystemClock.elapsedRealtime()+15_000L))
                                }
                            }
                        }
                    }
                }
            })
        } catch(_:RuntimeException){ if(request.active()) result(null) }
    }

    @Suppress("DEPRECATION")
    private fun pointClear(service: ActwireAccessibilityService, target: OcrWindow, x:Int, y:Int): Boolean {
        val windows=service.windows ?: return false
        try {
            val app=windows.singleOrNull { it.id==target.id } ?: return false
            val rect=Rect()
            return windows.none { other ->
                other.id!=target.id && other.layer>=app.layer && run {
                    other.getBoundsInScreen(rect)
                    rect.contains(x,y)
                }
            }
        } finally { windows.forEach { it.recycle() } }
    }

    /** A physical confirmation is required by the host before this method can
     * be invoked. Capture a second image; only matching label and location may tap.
     * No claim of application outcome from dispatchGesture callback. */
    fun confirm(service: ActwireAccessibilityService, selected: OcrSelection, request: OcrRequest,
                freePoint:(Int,Int)->Boolean, result:(String)->Unit) {
        val original=selected.snapshot
        if(SystemClock.elapsedRealtime()>=original.expires || window(service)!=original.window) {
            result("Screen changed or visual choice expired. Nothing clicked."); return
        }
        scan(service,request) { fresh ->
            if(fresh==null || window(service)!=original.window || fresh.window!=original.window ||
                !VisualOcrPolicy.verified(selected.line,fresh.lines)) {
                result("Visual target changed. Nothing clicked."); return@scan
            }
            val b=selected.line.box
            val x=original.window.bounds.left+(b.left+b.right)/2
            val y=original.window.bounds.top+(b.top+b.bottom)/2
            if(!request.active() || !freePoint(x,y) || !pointClear(service,original.window,x,y)) { result("Visual target is covered. Nothing clicked."); return@scan }
            val path=Path().apply { moveTo(x.toFloat(),y.toFloat()) }
            val gesture=GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path,0,60)).build()
            val accepted=service.dispatchGesture(gesture,object:AccessibilityService.GestureResultCallback(){
                override fun onCompleted(gestureDescription:GestureDescription?) { if(request.active()) result("Visual tap dispatched · OCR. Outcome not verified.") }
                override fun onCancelled(gestureDescription:GestureDescription?) { if(request.active()) result("Visual tap cancelled; outcome not verified.") }
            },main)
            if(!accepted) result("Android rejected the visual tap.")
        }
    }
}
