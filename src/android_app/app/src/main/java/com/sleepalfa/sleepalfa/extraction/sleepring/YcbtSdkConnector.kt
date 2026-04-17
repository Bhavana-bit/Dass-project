package com.sleepalfa.sleepalfa.extraction.sleepring

import com.yucheng.ycbtsdk.Constants
import com.yucheng.ycbtsdk.YCBTClient
import com.yucheng.ycbtsdk.response.BleConnectResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

/**
 * Owns the YCBT SDK BLE connection lifecycle: registers the state callback,
 * drives `reconnectDevice`, and exposes `disconnect`. Progress goes through
 * [YcbtLogger]; this class has no direct UI dependency.
 */
internal class YcbtSdkConnector(private val logger: YcbtLogger) {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 30_000L
        private const val SETTLE_AFTER_CONNECT_MS = 1_500L
    }

    /** MAC of the target ring. Must be set before calling [connect]. */
    var deviceMac: String = "unknown"

    private var registered = false

    @Volatile
    private var waiter: CompletableDeferred<Boolean>? = null

    private val stateCallback = BleConnectResponse { state ->
        logger.log("SDK BLE state → ${describeSdkState(state)}")
        when (state) {
            Constants.BLEState.ReadWriteOK -> waiter?.complete(true)
            Constants.BLEState.Disconnect  -> waiter?.complete(false)
        }
    }

    val isInitialised: Boolean get() = registered

    /** Register the state callback with the SDK. Idempotent. */
    fun init() {
        if (registered) return
        logger.log("initSdk() — registering BLE state callback …")
        try {
            YCBTClient.registerBleStateChange(stateCallback)
            registered = true
            logger.log("initSdk() — SDK callback registered OK")
        } catch (e: Exception) {
            logger.log("initSdk() — EXCEPTION: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** Connect to [deviceMac]. Returns true when the SDK reaches `ReadWriteOK`. */
    suspend fun connect(): Boolean {
        if (deviceMac == "unknown" || deviceMac.isBlank()) {
            logger.log("connectToDevice() — no MAC address set, cannot connect")
            return false
        }

        if (YCBTClient.connectState() == Constants.BLEState.ReadWriteOK) {
            logger.log("connectToDevice() — SDK already connected (ReadWriteOK)")
            return true
        }

        logger.log("connectToDevice() — reconnecting via SDK to $deviceMac …")
        val pending = CompletableDeferred<Boolean>()
        waiter = pending

        val connected = try {
            YCBTClient.reconnectDevice(deviceMac) { code ->
                logger.log("connectToDevice() — reconnectDevice callback code=$code")
            }
            withTimeout(CONNECT_TIMEOUT_MS) { pending.await() }
        } catch (e: Exception) {
            logger.log("connectToDevice() — EXCEPTION: ${e.javaClass.simpleName}: ${e.message}")
            false
        } finally {
            waiter = null
        }

        if (connected) {
            // Give the ring firmware a moment to settle before issuing data commands.
            logger.log("connectToDevice() — ReadWriteOK, settling ${SETTLE_AFTER_CONNECT_MS} ms …")
            delay(SETTLE_AFTER_CONNECT_MS)
        }
        return connected
    }

    fun disconnect() {
        try { YCBTClient.disconnectBle() } catch (_: Exception) { }
    }

    fun describeConnectionState(): String = try {
        val state = YCBTClient.connectState()
        "connectState()=$state (${describeSdkState(state)})"
    } catch (e: Exception) {
        "connectState() threw ${e.javaClass.simpleName}: ${e.message}"
    }

    private fun describeSdkState(state: Int): String = when (state) {
        Constants.BLEState.Disconnect    -> "Disconnected"
        Constants.BLEState.Disconnecting -> "Disconnecting"
        Constants.BLEState.Connecting    -> "Connecting"
        Constants.BLEState.ReadWriteOK   -> "ReadWriteOK"
        else                             -> "Unknown($state)"
    }
}
