package familycontrol.core

fun main() {
    for (code in listOf("1520", "1530", "1540")) check(RecoveryCode.valid(code, 15, 30))
    for (code in listOf("1519", "1541", "1565", "2400", "9999", "930", "１２３４")) {
        check(!RecoveryCode.valid(code, 15, 30))
    }
    check(RecoveryCode.valid("2355", 0, 5))
    check(!RecoveryCode.valid("2354", 0, 5))
    check(RecoveryCode.valid("0008", 23, 58))
    check(!RecoveryCode.valid("0009", 23, 58))
    check(RecoveryCode.valid("0905", 9, 5))
    val attempts = RecoveryAttempts()
    check(attempts.submit("9999", 15, 30, 1000) == RecoveryResult.WRONG)
    check(attempts.submit("9", 15, 30, 2000) == RecoveryResult.INCOMPLETE)
    check(attempts.submit("9999", 15, 30, 2000) == RecoveryResult.WRONG)
    check(attempts.submit("9999", 15, 30, 3000) == RecoveryResult.COOLDOWN)
    check(attempts.remainingMillis(3000) == 300000L)
    check(attempts.submit("1530", 15, 30, 302999) == RecoveryResult.COOLDOWN)
    check(attempts.submit("1530", 15, 30, 303000) == RecoveryResult.OPEN)
    val lease = checkNotNull(RestrictionLease.manual(1000, 30))
    check(lease.active(30999))
    check(!lease.active(31000))
    check(RestrictionLease.manual(1000, 0) == null)
    check(RestrictionLease.manual(1000, 7201) == null)
    println("Recovery core assertions passed")
}
