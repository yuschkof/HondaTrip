package io.hondatrip

import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

enum class VehicleTask(private val titleText: () -> String) {
    IDENTITY({ Ui.readingVinVehicleSession }), INSPECTION({ Ui.obdIiCheck }), FREEZE({ Ui.readingFreezeFrame });

    val title get() = titleText()
}

data class VehicleState(
    val identity: VehicleIdentity? = null,
    val tcm: TcmPassport? = null,
    val actuators: ActuatorSnapshot? = null,
    val report: VehicleReport? = null, val inspected: Instant? = null,
    val freeze: VehicleFreeze? = null, val captured: Instant? = null,
    val reading: VehicleTask? = null,
    val ecu: String = ""
)

// Owned by one connection. Only the polling thread does I/O or changes the result.
class VehicleSession {
    private val pending = AtomicReference<VehicleTask?>(VehicleTask.IDENTITY)
    private var state = VehicleState()
    internal val busy get() = pending.get()!=null
    internal fun request(task: VehicleTask) = pending.compareAndSet(null,task)
    internal fun snapshot() = state.copy(reading=pending.get())
    internal fun updateTcm(tcm: TcmPassport?, actuators: ActuatorSnapshot? = null) {
        state = state.copy(tcm = tcm ?: state.tcm, actuators = actuators ?: state.actuators)
    }

    internal fun process(
        ecu: String,
        publish: () -> Unit,
        hondaFallbackVin: (() -> VehicleIdentity)? = null,
        ask: (String)->String
    ) {
        val task=pending.get() ?: return
        publish()
        state=when(task) {
            VehicleTask.IDENTITY -> {
                var identity=VehicleObd.identify(ask)
                if (identity.maskedVin==null && hondaFallbackVin!=null) {
                    val alt = runCatching { hondaFallbackVin() }.getOrNull()
                    if (alt?.maskedVin != null) identity = alt
                }
                if (identity.groupHash!=null && identity.groupHash==state.identity?.groupHash)
                    state.copy(identity=identity,ecu=ecu)
                else VehicleState(identity=identity,tcm=state.tcm,actuators=state.actuators,ecu=ecu)
            }
            VehicleTask.INSPECTION -> state.copy(report=VehicleObd.inspect(ask),inspected=Instant.now())
            VehicleTask.FREEZE -> state.copy(freeze=VehicleObd.freeze(ask),captured=Instant.now())
        }
        pending.set(null)
        publish()
    }
}
