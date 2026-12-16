@file:Suppress("DEPRECATION")
package com.example.sensactphone

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.telecom.Call
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.os.Build

/** Patient-facing incoming and ongoing call UI. */
class CallActivity : Activity() {
    private val watcher: () -> Unit = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (CallController.hasCalls()) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        render()
    }

    override fun onStart() {
        super.onStart()
        AppState.watch(watcher)
    }

    override fun onStop() {
        AppState.unwatch(watcher)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        render()
    }

    private fun render() {
        val root = Ui.root(this)

        val calls = CallController.calls()

        // ---------------------------------------------------------
        // NO ACTIVE CALL
        // ---------------------------------------------------------

        if (calls.isEmpty()) {
            Ui.centeredText(root, "SensaCT Phone", 30f, true)

            val empty = Ui.card(root)

            Ui.centeredText(
                empty,
                "No live call",
                28f,
                true
            )

            Ui.notice(
                empty,
                "When a call arrives, the caller and large call controls will appear here."
            )

            Ui.patientButton(
                root,
                "Back to SensaCT home",
                Ui.navy
            ) {
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
                finish()
            }

            return
        }


        // ---------------------------------------------------------
        // LIVE CALL
        // ---------------------------------------------------------

        calls.forEach { call ->

            val card = Ui.card(root)

            // -----------------------------------------------------
            // CALLER INFORMATION FIRST
            // -----------------------------------------------------

            val name =
                CallController.callerName(call)

            val number =
                CallController.callerNumber(call)

            if (!name.isNullOrBlank()) {

                Ui.centeredText(
                    card,
                    name,
                    34f,
                    true
                )

                if (!number.isNullOrBlank()) {
                    Ui.centeredText(
                        card,
                        number,
                        22f
                    )
                }

            } else {

                Ui.centeredText(
                    card,
                    number ?: "Private / unknown caller",
                    30f,
                    true
                )
            }


            Ui.centeredText(
                card,
                CallController.stateName(call.state),
                21f,
                true,
                Ui.muted
            )


            // =====================================================
            // PUT IMPORTANT BUTTONS IMMEDIATELY HERE
            // =====================================================

            when (call.state) {

                // -------------------------------------------------
                // RINGING
                // -------------------------------------------------

                Call.STATE_RINGING -> {

                    Ui.patientButton(
                        card,
                        "ANSWER CALL",
                        Ui.teal
                    ) {
                        CallController.answer(call)
                    }

                    Ui.patientButton(
                        card,
                        "REJECT CALL",
                        Ui.red
                    ) {
                        CallController.reject(call)
                    }


                    // Instructions come AFTER the buttons.
                    Ui.instruction(
                        card,
                        "SensaCT short press",
                        "Answer the call and use the phone speaker."
                    )

                    Ui.instruction(
                        card,
                        "Hold for 3 seconds",
                        "Reject the incoming call."
                    )
                }


                // -------------------------------------------------
                // ACTIVE CALL
                // -------------------------------------------------

                Call.STATE_ACTIVE -> {

                    // Most important emergency/fallback button first.
                    Ui.patientButton(
                        card,
                        "END CALL",
                        Ui.red
                    ) {
                        CallController.end(call)
                    }


                    Ui.button(
                        card,
                        "Use phone speaker",
                        Ui.teal
                    ) {
                        CallController.requestSpeaker(call)
                    }


                    Ui.button(
                        card,
                        if (AppState.muted)
                            "Unmute microphone"
                        else
                            "Mute microphone"
                    ) {
                        CallController.mute()
                    }


                    Ui.button(
                        card,
                        "KEYPAD"
                    ) {
                        showDtmf(call)
                    }


                    if (
                        call.details.can(
                            Call.Details.CAPABILITY_HOLD
                        )
                    ) {

                        Ui.button(
                            card,
                            "Hold call"
                        ) {
                            CallController.hold(call)
                        }
                    }


                    Ui.instruction(
                        card,
                        "SensaCT switch",
                        "Short press ends the call. A long press is ignored while the call is active."
                    )
                }


                // -------------------------------------------------
                // HOLDING
                // -------------------------------------------------

                Call.STATE_HOLDING -> {

                    Ui.patientButton(
                        card,
                        "RESUME CALL",
                        Ui.teal
                    ) {
                        CallController.hold(call)
                    }

                    Ui.patientButton(
                        card,
                        "END CALL",
                        Ui.red
                    ) {
                        CallController.end(call)
                    }
                }


                // -------------------------------------------------
                // PHONE ACCOUNT
                // -------------------------------------------------

                Call.STATE_SELECT_PHONE_ACCOUNT -> {

                    Ui.patientButton(
                        card,
                        "CANCEL CALL",
                        Ui.red
                    ) {
                        CallController.end(call)
                    }

                    Ui.notice(
                        card,
                        "The phone is waiting for a calling account. Configure a default SIM or calling account in Android settings."
                    )
                }


                // -------------------------------------------------
                // ENDING
                // -------------------------------------------------

                Call.STATE_DISCONNECTING -> {

                    Ui.centeredText(
                        card,
                        "Ending call…",
                        28f,
                        true
                    )
                }


                // -------------------------------------------------
                // OTHER
                // -------------------------------------------------

                else -> {

                    Ui.patientButton(
                        card,
                        "END / CANCEL CALL",
                        Ui.red
                    ) {
                        CallController.end(call)
                    }
                }
            }


            // -----------------------------------------------------
            // CALLER PHOTO AFTER CONTROLS
            // -----------------------------------------------------

            addContactPhoto(
                card,
                call
            )
        }


        // ---------------------------------------------------------
        // SECONDARY STATUS INFORMATION AT BOTTOM
        // ---------------------------------------------------------

        val status = Ui.card(root)

        Ui.text(
            status,
            "Call status",
            20f,
            true
        )

        val remoteText =
            if (AppState.remoteEnabled)
                "SensaCT call control ON"
            else
                "SensaCT call control OFF"

        Ui.centeredText(
            status,
            remoteText,
            18f,
            true,
            if (AppState.remoteEnabled)
                Ui.teal
            else
                Ui.amber
        )

        Ui.centeredText(
            status,
            AppState.bleStatus,
            16f,
            false,
            Ui.muted
        )

        Ui.centeredText(
            status,
            AppState.routeStatus,
            18f,
            true,
            Ui.teal
        )


        Ui.button(
            root,
            "Back to SensaCT home"
        ) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )

            finish()
        }
    }


    private fun addContactPhoto(card: LinearLayout, call: Call) {

        // Contact photo API requires Android 14 or newer.
        // Skip the photo on the Android 11 patient phone.
        if (Build.VERSION.SDK_INT < 34) return

        if (checkSelfPermission(Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED) return

        val photoUri = call.details.contactPhotoUri ?: return

        try {
            contentResolver.openInputStream(photoUri)?.use { stream ->

                val drawable = Drawable.createFromStream(
                    stream,
                    photoUri.toString()
                ) ?: return

                val size = Ui.dp(this, 150)

                val image = ImageView(this).apply {
                    setImageDrawable(drawable)
                    scaleType = ImageView.ScaleType.CENTER_CROP

                    contentDescription =
                        CallController.callerName(call)
                            ?.let { "Photo of $it" }
                            ?: "Caller photo"
                }

                card.addView(
                    image,
                    LinearLayout.LayoutParams(size, size).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        bottomMargin = Ui.dp(this@CallActivity, 12)
                    }
                )
            }

        } catch (_: Exception) {
            // Caller name and number remain visible.
        }
    }


    private fun showDtmf(call: Call) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@CallActivity, 12), Ui.dp(this@CallActivity, 8), Ui.dp(this@CallActivity, 12), Ui.dp(this@CallActivity, 8))
        }

        listOf("123", "456", "789", "*0#").forEach { digits ->
            val row = Ui.row(layout)
            digits.forEach { digit ->
                Ui.smallButton(row, digit.toString()) {
                    CallController.dtmf(call, digit)
                }
            }
        }

        AlertDialog.Builder(this)
            .setTitle("Call keypad")
            .setView(layout)
            .setNegativeButton("Close", null)
            .show()
    }
}
