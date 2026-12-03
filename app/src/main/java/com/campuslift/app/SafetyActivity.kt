package com.campuslift.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.campuslift.app.databinding.ActivitySafetyBinding
import com.campuslift.app.ui.applySystemBars

/**
 * Safety & Help: practical tips and two emergency buttons.
 * Call 911 opens the phone's dial pad with 911 typed in (ACTION_DIAL never places the call itself).
 * Text 911 opens the messaging app in a conversation with 911 and an empty message box
 * (ACTION_SENDTO never sends anything). The student always makes the final tap, so no
 * CALL_PHONE or SEND_SMS permission is needed.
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
        binding.call911.setOnClickListener {
            openEmergencyApp(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$EMERGENCY_NUMBER")), R.string.no_dialer_app)
        }
        binding.text911.setOnClickListener {
            openEmergencyApp(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$EMERGENCY_NUMBER")), R.string.no_messages_app)
        }
    }

    /** Opens the phone's own app for [intent]; shows [missingAppMessage] if the device has none (e.g. a Wi-Fi-only tablet). */
    private fun openEmergencyApp(intent: Intent, missingAppMessage: Int) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, missingAppMessage, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val EMERGENCY_NUMBER = "911"
    }
}
