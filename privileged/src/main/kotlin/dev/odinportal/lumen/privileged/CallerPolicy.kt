package dev.odinportal.lumen.privileged

internal class CallerPolicy(private val appUid: Int) {
    init {
        require(appUid % PER_USER_RANGE >= FIRST_APPLICATION_UID) { "uid $appUid is not an application uid" }
    }

    fun isAllowed(callingUid: Int, transactionCode: Int): Boolean = when {
        callingUid == appUid -> true
        transactionCode == DESTROY_TRANSACTION && (callingUid == ROOT_UID || callingUid == SHELL_UID) -> true
        else -> false
    }

    companion object {
        /**
         * The code Shizuku sends (`ShizukuApiConstants.USER_SERVICE_TRANSACTION_destroy`): the AIDL id `16777114` of
         * `destroy()` plus [android.os.IBinder.FIRST_CALL_TRANSACTION]. Comparing the raw id refused Shizuku's destroy, so
         * Shizuku could never end a helper whose Lumen had died.
         */
        const val DESTROY_TRANSACTION = 16777115
        const val ROOT_UID = 0
        const val SHELL_UID = 2000
        const val FIRST_APPLICATION_UID = 10000
        const val PER_USER_RANGE = 100000
    }
}
