@file:Suppress("DEPRECATION")

package com.example.sensactphone

import android.annotation.TargetApi
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.OutcomeReceiver
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService

/**
 * Default-dialer service.
 * No headset audio profile, recording, or automatic answering.
 */
class SensactInCallService : InCallService() {

    var speakerConfirmed = false
        private set

    var audioAttempt = 0
        private set

    private var endpoints: List<CallEndpoint> = emptyList()

    // Prevent requesting the full-screen notification repeatedly
    // for the same incoming call.
    private var fullScreenShownForCall: Call? = null


    // =========================================================
    // SERVICE STARTUP
    // =========================================================

    override fun onCreate() {
        super.onCreate()

        CallController.attach(this)

        val channel = NotificationChannel(
            CHANNEL,
            "SensaCT incoming calls",
            NotificationManager.IMPORTANCE_HIGH
        )

        channel.description =
            "Incoming and ongoing SensaCT call controls"

        // Telecom itself provides the ringtone.
        // Do not create a second ringtone from the notification.
        channel.setSound(null, null)

        channel.enableVibration(true)

        channel.lockscreenVisibility =
            Notification.VISIBILITY_PRIVATE

        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }


    // =========================================================
    // NEW CALL
    // =========================================================

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)

        resetSpeakerConfirmation()

        fullScreenShownForCall = null

        CallController.add(call)

        // Primary path for locked-screen incoming calls.
        // Android can use the full-screen PendingIntent here.
        updateCallNotification()

        // Also attempt to bring our accessible CallActivity
        // to the foreground immediately.
        //
        // This is especially useful when the phone is unlocked.
        // Newer Android versions may still choose to keep a
        // heads-up notification instead.
        showControls()
    }


    // =========================================================
    // CALL REMOVED
    // =========================================================

    override fun onCallRemoved(call: Call) {
        CallController.remove(call)

        if (!CallController.hasCalls()) {
            resetSpeakerConfirmation()

            endpoints = emptyList()

            fullScreenShownForCall = null
        }

        super.onCallRemoved(call)
    }


    // =========================================================
    // ANDROID REQUESTS IN-CALL UI
    // =========================================================

    override fun onBringToForeground(showDialpad: Boolean) {
        showControls()
    }


    // =========================================================
    // OPEN ACCESSIBLE CALL SCREEN
    // =========================================================

    private fun showControls() {
        try {
            startActivity(
                Intent(this, CallActivity::class.java)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_NO_USER_ACTION
                    )
            )

            AppState.log(
                "Requested SensaCT call controls in foreground."
            )

        } catch (e: RuntimeException) {

            AppState.log(
                "Android kept the incoming-call notification in front; " +
                        "tap it to show SensaCT call controls."
            )
        }
    }


    // =========================================================
    // AUDIO STATE — ANDROID 11 THROUGH 13
    // =========================================================

    override fun onCallAudioStateChanged(
        audioState: CallAudioState
    ) {
        super.onCallAudioStateChanged(audioState)

        if (Build.VERSION.SDK_INT < 34) {

            speakerConfirmed =
                audioState.route == CallAudioState.ROUTE_SPEAKER

            val name = when (audioState.route) {

                CallAudioState.ROUTE_SPEAKER ->
                    "Speaker — confirmed by Android"

                CallAudioState.ROUTE_BLUETOOTH ->
                    "Bluetooth audio — NOT phone speaker"

                CallAudioState.ROUTE_EARPIECE ->
                    "Earpiece"

                CallAudioState.ROUTE_WIRED_HEADSET ->
                    "Wired headset"

                else ->
                    "Audio route ${audioState.route}"
            }

            AppState.audio(
                name,
                audioState.isMuted
            )

            if (speakerConfirmed) {
                CallController.onSpeakerConfirmed()
            } else {
                CallController.retrySpeakerIfNeeded()
            }
        }
    }


    // =========================================================
    // AVAILABLE ENDPOINTS — ANDROID 14+
    // =========================================================

    @TargetApi(34)
    override fun onAvailableCallEndpointsChanged(
        availableEndpoints: MutableList<CallEndpoint>
    ) {
        super.onAvailableCallEndpointsChanged(
            availableEndpoints
        )

        endpoints =
            availableEndpoints.toList()

        // Speaker often appears only after the call becomes ACTIVE.
        CallController.retrySpeakerIfNeeded()
    }


    // =========================================================
    // CURRENT AUDIO ENDPOINT — ANDROID 14+
    // =========================================================

    @TargetApi(34)
    override fun onCallEndpointChanged(
        callEndpoint: CallEndpoint
    ) {
        super.onCallEndpointChanged(callEndpoint)

        speakerConfirmed =
            callEndpoint.endpointType ==
                    CallEndpoint.TYPE_SPEAKER

        AppState.audio(
            if (speakerConfirmed) {
                "Speaker — confirmed by Android"
            } else {
                "${callEndpoint.endpointName} — confirmed by Android"
            }
        )

        if (speakerConfirmed) {
            CallController.onSpeakerConfirmed()
        } else {
            CallController.retrySpeakerIfNeeded()
        }
    }


    // =========================================================
    // MUTE STATE — ANDROID 14+
    // =========================================================

    @TargetApi(34)
    override fun onMuteStateChanged(
        isMuted: Boolean
    ) {
        super.onMuteStateChanged(isMuted)

        AppState.audio(
            AppState.routeStatus,
            isMuted
        )
    }


    // =========================================================
    // SPEAKER CONFIRMATION
    // =========================================================

    /**
     * Reset state when starting a new call
     * or a new automatic speaker attempt.
     */
    fun resetSpeakerConfirmation() {
        speakerConfirmed = false
        audioAttempt++
    }


    fun beginSpeakerAttempt(): Int {
        speakerConfirmed = false
        audioAttempt++

        return audioAttempt
    }


    // =========================================================
    // REQUEST PHONE SPEAKER
    // =========================================================

    fun requestSpeakerRoute() {
        try {

            AppState.log(
                "Requesting phone loudspeaker."
            )

            if (Build.VERSION.SDK_INT >= 34) {

                val endpoint =
                    endpoints.firstOrNull {
                        it.endpointType ==
                                CallEndpoint.TYPE_SPEAKER
                    }

                if (endpoint == null) {

                    AppState.log(
                        "Speaker endpoint not available yet; " +
                                "waiting for Android endpoint update."
                    )

                    return
                }

                requestCallEndpointChange(
                    endpoint,
                    mainExecutor,

                    object :
                        OutcomeReceiver<
                                Void,
                                CallEndpointException
                                > {

                        override fun onResult(
                            result: Void?
                        ) {
                            AppState.log(
                                "Speaker endpoint request accepted; " +
                                        "waiting for Android route confirmation."
                            )
                        }

                        override fun onError(
                            error: CallEndpointException
                        ) {
                            AppState.log(
                                "Speaker request failed: ${error.code}"
                            )
                        }
                    }
                )

            } else {

                // Android 11 patient-phone path.
                setAudioRoute(
                    CallAudioState.ROUTE_SPEAKER
                )
            }

        } catch (e: RuntimeException) {

            AppState.log(
                "Speaker request error: " +
                        e.javaClass.simpleName
            )
        }
    }


    // =========================================================
    // CALL NOTIFICATION
    // =========================================================

    fun updateCallNotification() {

        val manager =
            getSystemService(
                NotificationManager::class.java
            )

        val calls =
            CallController.calls()

        if (calls.isEmpty()) {

            manager.cancel(ID)

            fullScreenShownForCall = null

            return
        }


        val ringingCall =
            calls.firstOrNull {
                it.state == Call.STATE_RINGING
            }

        val ringing =
            ringingCall != null


        // -----------------------------------------------------
        // CALL ACTIVITY INTENT
        // -----------------------------------------------------

        val intent =
            Intent(
                this,
                CallActivity::class.java
            )
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_NO_USER_ACTION
                )


        val pi =
            PendingIntent.getActivity(
                this,
                40,
                intent,

                PendingIntent.FLAG_UPDATE_CURRENT or
                        PendingIntent.FLAG_IMMUTABLE
            )


        // -----------------------------------------------------
        // NOTIFICATION TITLE
        // -----------------------------------------------------

        val title =
            if (ringingCall != null) {

                val who =
                    CallController.callerLabel(
                        ringingCall
                    )

                if (
                    who ==
                    "Private / unknown caller"
                ) {
                    "Incoming call"
                } else {
                    who
                }

            } else {

                "SensaCT call controls"
            }


        // -----------------------------------------------------
        // NOTIFICATION MESSAGE
        // -----------------------------------------------------

        val text =
            if (ringing) {

                "Short press SensaCT to answer • " +
                        "hold for 3 seconds to reject"

            } else {

                AppState.callStatus
            }


        // -----------------------------------------------------
        // REQUEST FULL SCREEN ONLY ONCE PER RINGING CALL
        // -----------------------------------------------------

        val shouldShowFullScreen =
            ringingCall != null &&
                    fullScreenShownForCall !== ringingCall


        // -----------------------------------------------------
        // BUILD NOTIFICATION
        // -----------------------------------------------------

        val notification =
            Notification.Builder(
                this,
                CHANNEL
            )
                .setSmallIcon(
                    android.R.drawable.sym_action_call
                )
                .setContentTitle(title)
                .setContentText(text)
                .setCategory(
                    Notification.CATEGORY_CALL
                )
                .setVisibility(
                    Notification.VISIBILITY_PRIVATE
                )
                .setOngoing(true)
                .setContentIntent(pi)
                .setPriority(
                    Notification.PRIORITY_MAX
                )
                .setOnlyAlertOnce(
                    !shouldShowFullScreen
                )


        // -----------------------------------------------------
        // FULL-SCREEN INCOMING CALL
        // -----------------------------------------------------

        if (shouldShowFullScreen) {

            notification.setFullScreenIntent(
                pi,
                true
            )

            fullScreenShownForCall =
                ringingCall

            AppState.log(
                "Incoming call: requesting full-screen " +
                        "SensaCT controls."
            )
        }


        if (!ringing) {
            fullScreenShownForCall = null
        }


        manager.notify(
            ID,
            notification.build()
        )
    }


    // =========================================================
    // SERVICE SHUTDOWN
    // =========================================================

    override fun onDestroy() {

        audioAttempt++

        CallController.detach(this)

        getSystemService(
            NotificationManager::class.java
        ).cancel(ID)

        super.onDestroy()
    }


    // =========================================================
    // CONSTANTS
    // =========================================================

    companion object {

        // New channel ID so Android creates a fresh
        // high-importance incoming-call channel.
        const val CHANNEL =
            "sensact_calls_v2"

        const val ID =
            42
    }
}