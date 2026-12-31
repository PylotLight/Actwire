package com.pylotlight.actwire

fun main() {
    val original = MediaReading(12, 0, 15, false, "speaker|topology")
    val applied = original.copy(index = 3)
    check(MediaVolumePolicy.target(original, 20) == 3) // ABSOLUTE 20% of 15 steps, not 20% of 12
    check(MediaVolumePolicy.target(original, 50) == 8)
    check(MediaVolumePolicy.target(original, 0) == 0)
    check(MediaVolumePolicy.target(original, 100) == null)
    check(MediaVolumePolicy.target(original.copy(index = 2), 20) == null) // never raise quieter media
    check(MediaVolumePolicy.target(original.copy(muted = true), 20) == null)
    check(MediaVolumePolicy.target(original.copy(route = ""), 20) == null)
    check(MediaVolumePolicy.target(original.copy(maximum = 0), 20) == null)
    check(MediaVolumePolicy.target(original.copy(minimum = 2), 20) == 5)
    check(MediaVolumePolicy.percent(applied) == 20)
    check(MediaVolumePolicy.percent(original.copy(index = 8)) == 53)
    check(MediaPreference(true, -9).safePercent == 0)
    check(MediaPreference(true, 999).safePercent == 100)

    val lease = MediaSessionLease()
    check(!lease.claimAttempt())
    lease.begin()
    check(lease.claimAttempt())
    lease.set(MediaLease(original, applied))
    check(lease.hasLease())
    lease.begin() // a retry cannot acquire another lease or bounce volume
    check(!lease.claimAttempt())
    check(lease.observe(applied))
    check(lease.end(applied) == original)
    check(lease.end(applied) == null) // idempotent stop/failure/destroy

    // A manual volume change irrevocably relinquishes ownership, even
    // if the user later returns to the originally applied volume.
    lease.begin(); check(lease.claimAttempt()); lease.set(MediaLease(original, applied))
    check(!lease.observe(applied.copy(index = 5)))
    check(!lease.hasLease())
    check(!lease.claimAttempt())
    check(lease.end(applied) == null)

    // Changing route or mute state must never restore someone else's setting.
    lease.begin(); check(lease.claimAttempt()); lease.set(MediaLease(original, applied))
    check(lease.end(applied.copy(route = "bluetooth|other")) == null)
    lease.begin(); check(lease.claimAttempt()); lease.set(MediaLease(original, applied))
    check(lease.end(applied.copy(muted = true)) == null)
    lease.begin(); check(lease.claimAttempt()); lease.set(MediaLease(original, applied))
    check(!lease.observe(null)); check(lease.end(applied) == null)

    val muted = original.copy(index = 0, muted = true)
    lease.begin(); check(lease.claimAttempt()); lease.set(MediaLease(original, muted))
    check(lease.end(muted) == original)
    lease.begin(); check(lease.claimAttempt()); check(lease.end(null) == null)
    println("Absolute media target, quieter/mute guards, route/manual ownership, retry and idempotent restoration tests passed")
}
