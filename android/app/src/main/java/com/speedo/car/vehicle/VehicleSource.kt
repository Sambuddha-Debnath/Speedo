package com.speedo.car.vehicle

/**
 * A source of car data for the Car and Dash screens. [PhoneVehicleSource] (GPS and the phone's
 * gravity sensor, the same logic the Speedo PWA runs) is the only one today. An ELM327 OBD source
 * will implement this too and fill the engine fields of [com.speedo.core.VehicleSnapshot]; the
 * screens don't change.
 */
interface VehicleSource {
    fun start()
    fun stop()
    fun resetTrip() {}
}
