package com.campuslift.app

import android.os.Bundle
import android.util.TypedValue
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.campuslift.app.databinding.ActivitySafetyBinding
import com.campuslift.app.ui.applySystemBars

/**
 * Safety & Help: practical tips and two emergency buttons.
 * The Call 911 and Text 911 buttons are for the showcase only and deliberately have no action,
 * so pressing them never places a call or sends a message.
 */
class SafetyActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivitySafetyBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBars(binding.root)
        binding.toolbar.setTitle(R.string.safety_help)
        binding.toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
        binding.toolbar.setNavigationContentDescription(R.string.back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        val gap = (resources.displayMetrics.density * 6).toInt()
        listOf(R.string.safety_tip_wait, R.string.safety_tip_match, R.string.safety_tip_qr,
            R.string.safety_tip_share, R.string.safety_tip_emergency).forEach { tip ->
            binding.tips.addView(TextView(this).apply {
                text = getString(R.string.safety_tip_bullet, getString(tip))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(getColor(R.color.ink))
                setPadding(0, gap, 0, gap)
            })
        }
    }
}
