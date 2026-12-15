package com.example.mediaplayer

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.example.mediaplayer.databinding.ActivityMediaPlayerBinding
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.net.URL
import java.io.InputStream
import java.io.RandomAccessFile
import java.io.IOException

@UnstableApi
class MediaPlayerActivity : AppCompatActivity(), SensorEventListener {
    private lateinit var binding: ActivityMediaPlayerBinding
    private lateinit var player: ExoPlayer
    private lateinit var trackSelector: DefaultTrackSelector
    private lateinit var sensorManager: SensorManager
    private var lightSensor: Sensor? = null
    private var isFullscreen = false
    private lateinit var brightnessTextView: TextView
    private lateinit var bitrateTextView: TextView
    private lateinit var videoQualityTextView: TextView
    private var ambientLux: Float = 0.0f
    private var cumulativeBitrate = 0L
    private var numBitrateSamples = 0
    private var stallDuration = 0L
    private var stallStartTime = 0L
    private lateinit var logFile: File
    private lateinit var logWriter: OutputStreamWriter
    private var playbackStartTime: Long = 0

    private val REQUEST_WRITE_EXTERNAL_STORAGE = 1

    companion object {
        const val MODE_DEFAULT = "default"
        const val MODE_LOWEST_BITRATE = "lowest_bitrate"
        const val MODE_HIGHEST_BITRATE = "highest_bitrate"
    }

    @SuppressLint("SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMediaPlayerBinding.inflate(layoutInflater)
        enableEdgeToEdge()
        setContentView(binding.root)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)

        brightnessTextView = findViewById(R.id.brightness_value)
        bitrateTextView = findViewById(R.id.bitrate_value)
        videoQualityTextView = findViewById(R.id.video_quality_value)

        val url = intent.getStringExtra("url")!!
        ambientLux = intent.getFloatExtra("lux", 0.0f)

        val logFileName = "media_player_log_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.txt"
        logFile = File(getExternalFilesDir(null), logFileName)
        logWriter = OutputStreamWriter(FileOutputStream(logFile, true))

        checkStoragePermission()

        val adaptiveTrackSelectionFactory = AdaptiveTrackSelection.Factory()
        trackSelector = DefaultTrackSelector(this, adaptiveTrackSelectionFactory)
        val bandwidthMeter = DefaultBandwidthMeter.Builder(this).build()

        bandwidthMeter.addEventListener(Handler(Looper.getMainLooper())) { _, _, bitrateEstimate ->
            runOnUiThread {
                val downloadBitrate = bitrateEstimate / 1000 // 转换为 kbps
                bitrateTextView.text = "Download Bitrate: $downloadBitrate kbps"
                cumulativeBitrate += bitrateEstimate
                numBitrateSamples++
                logData("Download Bitrate: $downloadBitrate kbps", ambientLux)
            }
        }

        player = ExoPlayer.Builder(this)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(bandwidthMeter)
            .build()
        binding.playerView.player = player

        val mediaSource: MediaSource = createMediaSource(url)
        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true

        // 应用轨道选择模式
        val mode = intent.getStringExtra("mode") ?: MODE_DEFAULT
        applyTrackSelectionMode(mode)

        extractAndDisplayVideoQuality(url)

        val fullscreenButton: Button = findViewById(R.id.fullscreen_button)
        fullscreenButton.setOnClickListener {
            toggleFullscreen()
        }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        playbackStartTime = System.currentTimeMillis()
        keepPlaybackInfoVisible()

        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
                super.onPlaybackStateChanged(eventTime, state)
                if (state == Player.STATE_BUFFERING) {
                    stallStartTime = System.currentTimeMillis()
                } else if (state == Player.STATE_READY && stallStartTime > 0) {
                    val stallEndTime = System.currentTimeMillis()
                    val stallTime = stallEndTime - stallStartTime
                    stallDuration += stallTime
                    logData("Stall Duration: $stallTime ms", ambientLux)
                    stallStartTime = 0
                }
            }
        })

        // 添加定期记录内存和CPU使用情况的代码
        val handler = Handler(Looper.getMainLooper())
        val usageLogger = object : Runnable {
            override fun run() {
                // cpu usage
                val runtime = Runtime.getRuntime()
                val usedMemInMB = (runtime.totalMemory() - runtime.freeMemory()) / 1048576L
                val maxHeapSizeInMB = runtime.maxMemory() / 1048576L
                Log.d("UsageStats", "Used Memory: $usedMemInMB MB / $maxHeapSizeInMB MB")

                // 记录CPU使用情况
                val cpuUsage = getCpuUsage()
                Log.d("UsageStats", "CPU Usage: $cpuUsage %")

                // report log
                logData("Used Memory: $usedMemInMB MB / $maxHeapSizeInMB MB", ambientLux)
                logData("CPU Usage: $cpuUsage %", ambientLux)

                handler.postDelayed(this, 1000) // every sceend
            }
        }
        handler.post(usageLogger)
    }

    private fun getCpuUsage(): Float {
        try {
            val pid = Process.myPid()
            val reader = RandomAccessFile("/proc/$pid/stat", "r")
            val load = reader.readLine()
            val toks = load.split("\\s+".toRegex())

            val utime = toks[13].toLong()
            val stime = toks[14].toLong()
            val cutime = toks[15].toLong()
            val cstime = toks[16].toLong()
            val startTime = toks[21].toLong()

            val uptime = SystemClock.elapsedRealtime() / 1000

            val totalTime = (uptime - startTime / 100).toFloat()
            val usage = ((utime + stime + cutime + cstime) / totalTime) * 100

            reader.close()
            return usage
        } catch (ex: IOException) {
            ex.printStackTrace()
        }
        return 0f
    }

    private fun toggleFullscreen() {
        if (isFullscreen) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            val params = binding.playerView.layoutParams
            params.width = ViewGroup.LayoutParams.MATCH_PARENT
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT
            binding.playerView.layoutParams = params
            binding.fullscreenButton.text = "Fullscreen"
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            val params = binding.playerView.layoutParams
            params.width = ViewGroup.LayoutParams.MATCH_PARENT
            params.height = ViewGroup.LayoutParams.MATCH_PARENT
            binding.playerView.layoutParams = params
            binding.fullscreenButton.text = "Exit Fullscreen"
        }
        isFullscreen = !isFullscreen
    }

    private fun checkStoragePermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQUEST_WRITE_EXTERNAL_STORAGE)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_WRITE_EXTERNAL_STORAGE) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {

            } else {


            }
        }
    }

    override fun onResume() {
        super.onResume()
        lightSensor?.also { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_LIGHT) {
            ambientLux = event.values[0]
            adjustBrightnessBasedOnAmbientLux(ambientLux)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
    }

    private fun adjustBrightnessBasedOnAmbientLux(ambientLux: Float) {
        val brightnessLevel = mapAmbientLuxToBrightness(ambientLux)
        updateTrackSelection(brightnessLevel)
        runOnUiThread {
            brightnessTextView.text = "Brightness: $ambientLux lx\nBrightness Level: $brightnessLevel"
            logData("Brightness Level: $brightnessLevel", ambientLux)
        }
    }

    private fun mapAmbientLuxToBrightness(lux: Float): String {
        return when {
            lux < 50 -> "-0.6"  // Corresponds to Representation id="250k_-0.6" (Brightness -0.6)
            lux < 100 -> "-0.4" // Corresponds to Representation id="250k_-0.4" (Brightness -0.4)
            lux < 150 -> "-0.2" // Corresponds to Representation id="250k_-0.2" (Brightness -0.2)
            lux < 250 -> "0.0"  // Corresponds to Representation id="250k_0.0" (Brightness 0.0)
            else -> "+0.2"      // Corresponds to the highest brightness level (Brightness +0.2)
        }
    }

    private fun updateTrackSelection(brightnessLevel: String) {
        val trackSelectorParameters = trackSelector.buildUponParameters()
            .setPreferredTextLanguage(brightnessLevel)
            .build()
        trackSelector.setParameters(trackSelectorParameters)

        val mappedTrackInfo = trackSelector.currentMappedTrackInfo
        if (mappedTrackInfo != null) {
            for (rendererIndex in 0 until mappedTrackInfo.rendererCount) {
                val trackGroups = mappedTrackInfo.getTrackGroups(rendererIndex)
                for (groupIndex in 0 until trackGroups.length) {
                    val trackGroup = trackGroups.get(groupIndex)
                    for (trackIndex in 0 until trackGroup.length) {
                        val format = trackGroup.getFormat(trackIndex)
                        if (format.id?.endsWith(brightnessLevel) == true) {
                            val selectionOverride = DefaultTrackSelector.SelectionOverride(groupIndex, trackIndex)
                            val parametersBuilder = trackSelector.buildUponParameters()
                                .setSelectionOverride(rendererIndex, trackGroups, selectionOverride)
                            trackSelector.setParameters(parametersBuilder.build())
                            return
                        }
                    }
                }
            }
        }
    }

    private fun createMediaSource(url: String): MediaSource {
        val dataSourceFactory = DefaultHttpDataSource.Factory()
        return if (url.endsWith(".mpd")) {
            DashMediaSource.Factory(dataSourceFactory).createMediaSource(MediaItem.fromUri(url))
        } else {
            ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(MediaItem.fromUri(url))
        }
    }

    private fun extractAndDisplayVideoQuality(url: String) {
        Thread {
            try {
                val inputStream: InputStream = URL(url).openStream()
                val factory = XmlPullParserFactory.newInstance()
                val parser = factory.newPullParser()
                parser.setInput(inputStream, null)

                var eventType = parser.eventType
                while (eventType != XmlPullParser.END_DOCUMENT) {
                    if (eventType == XmlPullParser.START_TAG && parser.name == "Representation") {
                        val bandwidth = parser.getAttributeValue(null, "bandwidth")
                        runOnUiThread {
                            videoQualityTextView.text = "Video Quality: ${bandwidth.toInt() / 1000} kbps"
                        }
                        break
                    }
                    eventType = parser.next()
                }
                inputStream.close()
            } catch (e: Exception) {
                Log.e("MediaPlayerActivity", "Error parsing MPD file", e)
            }
        }.start()
    }

    private fun logData(data: String, ambientLux: Float) {
        val elapsedMillis = System.currentTimeMillis() - playbackStartTime
        val timestamp = elapsedMillis / 1000.0 // 转换为秒
        val logEntry = "Timestamp: $timestamp, $data, Ambient Lux: $ambientLux, Stall Duration: $stallDuration\n"
        synchronized(logWriter) {
            logWriter.write(logEntry)
            logWriter.flush()
        }
    }

    private fun exportLogFile() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            == PackageManager.PERMISSION_GRANTED) {

            val externalStorage = getExternalFilesDir(null)
            if (externalStorage != null) {
                val externalLogFile = File(externalStorage, logFile.name)
                logFile.copyTo(externalLogFile, overwrite = true)
                Log.i("MediaPlayerActivity", "Log file exported to ${externalLogFile.absolutePath}")
                copyToDesktop(externalLogFile.absolutePath, "/Users/jojo/Desktop/Pro/AnalyseResult/${logFile.name}")
            }
        } else {
            Log.w("MediaPlayerActivity", "Write external storage permission not granted")
        }
    }

    private fun copyToDesktop(sourcePath: String, destinationPath: String) {
        try {
            val command = arrayOf("sh", "-c", "adb pull $sourcePath $destinationPath")
            val process = Runtime.getRuntime().exec(command)
            process.waitFor()
            Log.i("MediaPlayerActivity", "File copied to desktop: $destinationPath")
        } catch (e: Exception) {
            Log.e("MediaPlayerActivity", "Error copying file to desktop", e)
        }
    }
    private lateinit var handler: Handler
    private lateinit var usageLogger: Runnable


    override fun onStop() {

        super.onStop()
        handler.removeCallbacks(usageLogger)
        val playbackEndTime = System.currentTimeMillis()
        val playbackDuration = playbackEndTime - playbackStartTime

        if (playbackDuration > 60 * 1000) {
            player.playWhenReady = false
            if (stallDuration > 0) {
                synchronized(logWriter) {
                    logWriter.write("Total Stall Duration: $stallDuration ms\n")
                    logWriter.flush()
                }
            }
            logWriter.close()
            exportLogFile()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        player.release()
        handler.removeCallbacks(usageLogger)
    }

    private fun keepPlaybackInfoVisible() {
        val handler = Handler(Looper.getMainLooper())
        val runnable = object : Runnable {
            override fun run() {
                brightnessTextView.visibility = TextView.VISIBLE
                bitrateTextView.visibility = TextView.VISIBLE
                videoQualityTextView.visibility = TextView.VISIBLE
                handler.postDelayed(this, 1000)
            }
        }
        handler.post(runnable)
    }

    private fun applyTrackSelectionMode(mode: String) {
        when (mode) {
            MODE_LOWEST_BITRATE -> selectLowestBitrate()
            MODE_HIGHEST_BITRATE -> selectHighestBitrate()
            MODE_DEFAULT -> { /* No action needed, adaptive mode will be used */ }
        }
    }

    private fun selectLowestBitrate() {
        val trackSelectorParameters = trackSelector.buildUponParameters()
            .setPreferredTextLanguage("low_bitrate")
            .build()
        trackSelector.setParameters(trackSelectorParameters)

        val mappedTrackInfo = trackSelector.currentMappedTrackInfo
        if (mappedTrackInfo != null) {
            for (rendererIndex in 0 until mappedTrackInfo.rendererCount) {
                val trackGroups = mappedTrackInfo.getTrackGroups(rendererIndex)
                for (groupIndex in 0 until trackGroups.length) {
                    val trackGroup = trackGroups.get(groupIndex)
                    var lowestBitrateTrackIndex = 0
                    var lowestBitrate = Int.MAX_VALUE
                    for (trackIndex in 0 until trackGroup.length) {
                        val format = trackGroup.getFormat(trackIndex)
                        if (format.bitrate < lowestBitrate) {
                            lowestBitrate = format.bitrate
                            lowestBitrateTrackIndex = trackIndex
                        }
                    }
                    val selectionOverride = DefaultTrackSelector.SelectionOverride(groupIndex, lowestBitrateTrackIndex)
                    val parametersBuilder = trackSelector.buildUponParameters()
                        .setSelectionOverride(rendererIndex, trackGroups, selectionOverride)
                    trackSelector.setParameters(parametersBuilder.build())
                }
            }
        }
    }

    private fun selectHighestBitrate() {
        val trackSelectorParameters = trackSelector.buildUponParameters()
            .setMinVideoBitrate(0)
            .build()
        trackSelector.setParameters(trackSelectorParameters)

        val mappedTrackInfo = trackSelector.currentMappedTrackInfo
        if (mappedTrackInfo != null) {
            for (rendererIndex in 0 until mappedTrackInfo.rendererCount) {
                val trackGroups = mappedTrackInfo.getTrackGroups(rendererIndex)
                for (groupIndex in 0 until trackGroups.length) {
                    val trackGroup = trackGroups.get(groupIndex)
                    var highestBitrateTrackIndex = 0
                    var highestBitrate = 0
                    for (trackIndex in 0 until trackGroup.length) {
                        val format = trackGroup.getFormat(trackIndex)
                        if (format.bitrate > highestBitrate) {
                            highestBitrate = format.bitrate
                            highestBitrateTrackIndex = trackIndex
                        }
                    }
                    val selectionOverride = DefaultTrackSelector.SelectionOverride(groupIndex, highestBitrateTrackIndex)
                    val parametersBuilder = trackSelector.buildUponParameters()
                        .setSelectionOverride(rendererIndex, trackGroups, selectionOverride)
                    trackSelector.setParameters(parametersBuilder.build())
                }
            }
        }
    }
}
