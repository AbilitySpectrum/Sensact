package com.example.sensactphone

/** Host-side Kotlin tests; no Android runtime required. */
fun main() {
    var assertions = 0
    fun checkCase(condition: Boolean, name: String) {
        check(condition) { "FAILED: $name" }; assertions++; println("PASS: $name")
    }
    checkCase(ButtonPolicy.action(CallPhase.IDLE, 0, 1000L, 0L) == ButtonAction.IGNORE, "idle does not answer")
    checkCase(ButtonPolicy.action(CallPhase.RINGING, 1, 1000L, 0L) == ButtonAction.ANSWER, "one ringing call answers")
    checkCase(ButtonPolicy.action(CallPhase.ACTIVE, 1, 5000L, 0L) == ButtonAction.END, "one active call ends")
    checkCase(ButtonPolicy.action(CallPhase.CONNECTING, 1, 5000L, 0L) == ButtonAction.IGNORE, "connecting ignores press")
    checkCase(ButtonPolicy.action(CallPhase.ENDING, 1, 5000L, 0L) == ButtonAction.IGNORE, "ending ignores press")
    checkCase(ButtonPolicy.action(CallPhase.ACTIVE, 1, 1200L, 1500L) == ButtonAction.IGNORE, "post-answer guard prevents quick hang-up")
    checkCase(ButtonPolicy.action(CallPhase.ACTIVE, 1, 1500L, 1500L) == ButtonAction.END, "guard expires")
    checkCase(ButtonPolicy.action(CallPhase.RINGING, 2, 5000L, 0L) == ButtonAction.IGNORE, "multiple calls pause remote actions")
    checkCase(ButtonPolicy.action(CallPhase.OTHER, 1, 5000L, 0L) == ButtonAction.IGNORE, "held or unsupported state ignored")
    val sequence = ButtonSequence()
    checkCase(sequence.accept("READY") == null, "READY is not a button press")
    checkCase(sequence.accept("BUTTON") == null, "unnumbered event rejected")
    checkCase(sequence.accept("BUTTON:1") == 1L, "first numbered event accepted")
    checkCase(sequence.accept("BUTTON:1") == null, "duplicate event rejected")
    checkCase(sequence.accept("BUTTON:2") == 2L, "next numbered event accepted")
    checkCase(sequence.accept("BUTTON:1") == null, "out-of-order event rejected")
    checkCase(sequence.accept("BUTTON:-1") == null, "negative number rejected")
    checkCase(sequence.accept("BUTTON:4294967296") == null, "out-of-range uint32 rejected")
    checkCase(sequence.accept("BUTTON:2\n") == null, "extra bytes rejected")
    checkCase(sequence.accept("BUTTON:three") == null, "non-numeric event rejected")
    sequence.reset()
    checkCase(sequence.accept("BUTTON:1") == 1L, "counter restarts on new BLE connection")
    sequence.reset()
    checkCase(sequence.accept("BUTTON:4294967295") == 4294967295L, "uint32 maximum accepted")
    checkCase(sequence.accept("BUTTON:0") == 0L, "uint32 wrap accepted")
    println("\n$assertions / $assertions assertions passed.")
}
