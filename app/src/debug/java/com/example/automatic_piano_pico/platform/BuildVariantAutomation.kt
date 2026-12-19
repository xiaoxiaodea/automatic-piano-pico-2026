package com.example.automatic_piano_pico.platform

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.util.Log

internal fun configureBuildVariantAutomation(
    activity: LaunchActivity,
    intent: Intent?,
) {
    Phase4AcceptanceAutomation.configure(
        intent = intent,
        debuggable =
            activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
    )
    if (Phase4AcceptanceAutomation.enabled) {
        Log.i(
            "AutomaticPiano",
            "phase4_acceptance_configured run_id=${Phase4AcceptanceAutomation.runId}",
        )
    }
    if (Phase4AcceptanceAutomation.showcase) {
        Log.i(
            "AutomaticPiano",
            "showcase_configured piece=${Phase4AcceptanceAutomation.showcasePiece}",
        )
    }
}
