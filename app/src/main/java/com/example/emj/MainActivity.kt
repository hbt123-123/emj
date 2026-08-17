package com.example.emj

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    /** 预览用 Bitmap 的最长边，防止加载超大照片导致 OOM */
    private val previewMaxSize = 1024

    private lateinit var imagePreview: ImageView
    private lateinit var editTopText: TextInputEditText
    private lateinit var editBottomText: TextInputEditText
    private lateinit var btnSelectImage: MaterialButton
    private lateinit var btnGenerateGif: MaterialButton
    private lateinit var btnShareWeChat: MaterialButton
    private lateinit var textStatus: TextView

    private var sourceBitmap: Bitmap? = null
    private var gifFile: File? = null

    // 图片选择回调
    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                // 回收旧 Bitmap，避免内存泄漏
                sourceBitmap?.recycle()

                val bitmap = decodeSampledBitmap(uri, previewMaxSize)
                    ?: throw IllegalStateException(getString(R.string.load_image_failed_short))
                sourceBitmap = bitmap
                imagePreview.setImageBitmap(bitmap)
                textStatus.text = getString(R.string.status_no_text)
            } catch (e: Exception) {
                Toast.makeText(this, getString(R.string.load_image_failed, e.message), Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        initViews()
        setupListeners()
    }

    override fun onDestroy() {
        super.onDestroy()
        sourceBitmap?.recycle()
        sourceBitmap = null
    }

    private fun initViews() {
        imagePreview = findViewById(R.id.imagePreview)
        editTopText = findViewById(R.id.editTopText)
        editBottomText = findViewById(R.id.editBottomText)
        btnSelectImage = findViewById(R.id.btnSelectImage)
        btnGenerateGif = findViewById(R.id.btnGenerateGif)
        btnShareWeChat = findViewById(R.id.btnShareWeChat)
        textStatus = findViewById(R.id.textStatus)
    }

    private fun setupListeners() {
        btnSelectImage.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }

        btnGenerateGif.setOnClickListener {
            generateGif()
        }

        btnShareWeChat.setOnClickListener {
            shareToWeChat()
        }
    }

    /**
     * 按目标最长边采样解码图片，避免把相机原图（可能 4000x3000）整体载入内存。
     * API 28+ 使用 ImageDecoder，低版本使用 BitmapFactory 分步解码。
     */
    private fun decodeSampledBitmap(uri: Uri, maxSize: Int): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val source = ImageDecoder.createSource(contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val size = info.size
                    val longest = maxOf(size.width, size.height)
                    if (longest > maxSize) {
                        val ratio = maxSize.toFloat() / longest
                        decoder.setTargetSize(
                            (size.width * ratio).toInt().coerceAtLeast(1),
                            (size.height * ratio).toInt().coerceAtLeast(1)
                        )
                    }
                }
            } catch (e: Exception) {
                null
            }
        } else {
            decodeSampledBitmapLegacy(uri, maxSize)
        }
    }

    @Suppress("DEPRECATION")
    private fun decodeSampledBitmapLegacy(uri: Uri, maxSize: Int): Bitmap? {
        try {
            // 第一步：只读取尺寸
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            var longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / 2 >= maxSize) {
                longest /= 2
                sample *= 2
            }

            // 第二步：按采样率解码
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            return contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (e: Exception) {
            return null
        }
    }

    /** 生成 GIF（协程异步执行） */
    private fun generateGif() {
        val bitmap = sourceBitmap
        if (bitmap == null) {
            textStatus.text = getString(R.string.status_select_first)
            return
        }

        val topText = editTopText.text?.toString() ?: ""
        val bottomText = editBottomText.text?.toString() ?: ""

        textStatus.text = getString(R.string.status_generating)
        btnGenerateGif.isEnabled = false
        btnShareWeChat.isEnabled = false

        // 使用协程在 IO 线程生成 GIF
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val frames = MemeGenerator.generateFrames(bitmap, topText, bottomText)
                val outputFile = File(cacheDir, "meme_${System.currentTimeMillis()}.gif")
                val encoder = AnimatedGifEncoder()
                encoder.setDelay(300) // 每帧 300ms
                encoder.setRepeat(0)  // 无限循环

                FileOutputStream(outputFile).use { fos ->
                    encoder.start(fos)
                    for (frame in frames) {
                        encoder.addFrame(frame)
                        frame.recycle()
                    }
                    encoder.finish()
                }

                gifFile = outputFile

                withContext(Dispatchers.Main) {
                    textStatus.text = getString(R.string.status_done)
                    btnGenerateGif.isEnabled = true
                    btnShareWeChat.isEnabled = true
                    val preview = BitmapFactory.decodeFile(outputFile.absolutePath)
                    if (preview != null) {
                        // 回收 ImageView 中旧的 Bitmap
                        val oldDrawable = imagePreview.drawable
                        if (oldDrawable is BitmapDrawable) {
                            val oldBmp = oldDrawable.bitmap
                            if (oldBmp != null && oldBmp != sourceBitmap) {
                                oldBmp.recycle()
                            }
                        }
                        imagePreview.setImageBitmap(preview)
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    textStatus.text = getString(R.string.status_generate_failed, e.message)
                    btnGenerateGif.isEnabled = true
                    btnShareWeChat.isEnabled = true
                }
            }
        }
    }

    /** 分享 GIF 到微信 */
    private fun shareToWeChat() {
        val file = gifFile
        if (file == null || !file.exists()) {
            textStatus.text = getString(R.string.status_select_first)
            Toast.makeText(this, getString(R.string.status_generate_gif_first), Toast.LENGTH_SHORT).show()
            return
        }

        if (!isWeChatInstalled()) {
            Toast.makeText(this, getString(R.string.wechat_not_found), Toast.LENGTH_LONG).show()
            return
        }

        // URI 只创建一次，try/catch 共用
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)

        // 先尝试直接打开微信（不使用 createChooser）
        val weChatIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/gif"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            setPackage("com.tencent.mm")
        }

        try {
            startActivity(weChatIntent)
            textStatus.text = getString(R.string.status_shared)
        } catch (e: ActivityNotFoundException) {
            // 微信无法直接接收，回退到系统分享选择器
            val genericIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/gif"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                startActivity(Intent.createChooser(genericIntent, getString(R.string.share_wechat)))
                textStatus.text = getString(R.string.status_shared)
            } catch (e2: Exception) {
                textStatus.text = getString(R.string.status_share_failed)
            }
        }
    }

    /** 检查微信是否安装 */
    private fun isWeChatInstalled(): Boolean {
        return try {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                android.content.pm.PackageManager.PackageInfoFlags.of(0)
            } else {
                null
            }
            if (flags != null) {
                packageManager.getPackageInfo("com.tencent.mm", flags)
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo("com.tencent.mm", 0)
            }
            true
        } catch (e: Exception) {
            false
        }
    }
}