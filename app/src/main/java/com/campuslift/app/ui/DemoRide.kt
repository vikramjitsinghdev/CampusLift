package com.campuslift.app.ui

internal object DemoRide {
    const val DURATION_MS = 30_000L
    private const val QR_DURATION_MS = 120_000L

    /**
     * Text inside the team's student QR picture (res/drawable-nodpi/student_qr.png), shown by
     * "Student: Show QR". It is accepted for the student check-in step of any booking and does not expire.
     * [code] still makes the generated, expiring codes (used for the driver step).
     */
    const val STUDENT_QR_TEXT = "https://youtu.be/dQw4w9WgXcQ?si=vFvuptl7pmCpXaX2"

    fun code(bookingId: Int, stage: Int, now: Long): String =
        "CampusLift-demo:$bookingId:$stage:${now + QR_DURATION_MS}"

    fun accepts(code: String, bookingId: Int, stage: Int, now: Long): Boolean {
        if (stage == 0 && code.trim() == STUDENT_QR_TEXT) return true
        val parts = code.split(':', limit = 5)
        if (stage !in 0..1 || parts.size != 4) return false
        val expires = parts[3].toLongOrNull() ?: return false
        return parts[0] == "CampusLift-demo" && parts[1] == bookingId.toString() &&
            parts[2] == stage.toString() && expires in now..(now + QR_DURATION_MS)
    }

    fun progress(startedAt: Long, now: Long): Double =
        ((now - startedAt).toDouble() / DURATION_MS).coerceIn(0.0, 1.0)
}
