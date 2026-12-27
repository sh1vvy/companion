package com.sh1vvy.companion.muse

import java.util.concurrent.Executor

internal class PairingAttempt(private val stopper: Executor, private val stop: () -> Unit) {
    @Volatile var cancelled = false
        private set
    private var finished = false

    fun cancel() {
        cancelled = true
        stopper.execute {
            synchronized(this) {
                if (!finished) stop()
            }
        }
    }

    // Python stops whichever setup is live. The pair worker must wait for any stop already
    // in progress before allowing a retry. The UI only queues work and never takes this lock.
    @Synchronized fun finish() { finished = true }
}
