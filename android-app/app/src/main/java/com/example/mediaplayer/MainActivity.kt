package com.example.mediaplayer

import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.util.UnstableApi
import com.example.mediaplayer.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var sensorManager: SensorManager
    private var lightSensor: Sensor? = null
    private var currentLux: Float = 0.0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 初始化传感器管理器和光传感器
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)

        // 设置按钮点击事件
        binding.btn1.setOnClickListener {
            val url = ""
            goToPlayerPage(url, "default")
        }

        binding.btn2.setOnClickListener {
            val url = ""
            goToPlayerPage(url, "default")
        }

        binding.btn3.setOnClickListener {
            val url = ""
            goToPlayerPage(url, "default")
        }

        binding.btn4.setOnClickListener {
            val url = "http://192.168.1.103:8081/videos/test_video1_output/manifest.mpd"
            goToPlayerPage(url, "default")
        }

        binding.btnHighBitrate.setOnClickListener {
            val url = "http://192.168.1.103:8081/videos/test_video1_output/manifest.mpd"
            goToPlayerPage(url, "high")
        }

        binding.btnLowBitrate.setOnClickListener {
            val url = "http://192.168.1.103:8081/videos/test_video1_output/manifest.mpd"
            goToPlayerPage(url, "low")
        }

        // 处理系统窗口内嵌
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        // 注册传感器监听器
        lightSensor?.also { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onPause() {
        super.onPause()
        // 注销传感器监听器
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_LIGHT) {
            currentLux = event.values[0]
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        //
    }

    @OptIn(UnstableApi::class)
    private fun goToPlayerPage(url: String, bitrateOption: String) {
        val intent = Intent(this, MediaPlayerActivity::class.java)
        intent.putExtra("url", url)
        intent.putExtra("lux", currentLux)
        intent.putExtra("bitrate_option", bitrateOption)
        startActivity(intent)
    }
}
