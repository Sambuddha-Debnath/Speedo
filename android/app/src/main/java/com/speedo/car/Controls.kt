package com.speedo.car

import com.speedo.car.link.IphoneLink
import com.speedo.car.vehicle.PhoneVehicleSource
import com.speedo.core.AmsCommand

/** What the screens can ask the iPhone link to do. */
object Controls {
    @Volatile
    var link: IphoneLink? = null

    @Volatile
    var vehicle: PhoneVehicleSource? = null

    fun levelHere() = vehicle?.levelHere()

    fun resetTrip() = vehicle?.resetTrip()

    fun media(command: AmsCommand) {
        link?.media(command) ?: Glance.log("Music control ignored: the iPhone is not linked")
    }

    fun answerCall(uid: Long) = link?.notificationAction(uid, positive = true)

    fun declineCall(uid: Long) = link?.notificationAction(uid, positive = false)

    fun notificationAction(uid: Long, positive: Boolean) = link?.notificationAction(uid, positive)
}
