metadata {
    definition(
        name: "mmWave Tracker",
        namespace: "custom",
        author: "lnjustin",
        importUrl: "",
    ) {
        capability "Initialize"
        capability "Sensor"
        capability "Refresh"

        attribute "mmwaveTargetCount", "number"
        attribute "mmwaveTargets", "string"
        
        // Attributes for up to 4 targets
        (1..4).each { i ->
            attribute "target${i}_x", "number"
            attribute "target${i}_y", "number"
            attribute "target${i}_z", "number"
            attribute "target${i}_dop", "number"
            attribute "target${i}_id", "number"
        }
    }

    preferences {
        input name: "inovelliDevice", type: "text", title: "Zigbee Device Network ID of Inovelli mmWave", description: "Enter the device network ID of the Inovelli mmWave device", required: true
        input name: "debugEnable", type: "bool", title: "Enable debug logging", defaultValue: false
    }
}

def installed() {
    log.info "${device.displayName} installed"
    initialize()
}

def updated() {
    log.info "${device.displayName} preferences updated"
    unschedule()
    initialize()
}

def initialize() {
    log.info "${device.displayName} initializing"
    bindMmWaveCluster()
}

def refresh() {
    log.info "${device.displayName} refresh called"
    // Optionally, could send readAttribute 107 to check target info report is enabled
}

// ---------------------------
// Binding
// ---------------------------
def bindMmWaveCluster() {
    if (!inovelliDevice) {
        log.warn "No Inovelli device network ID set"
        return
    }

    log.info "${device.displayName} binding mmWave cluster 0xFC32 to this tracker"

    // Endpoint of tracker
    def endpoint = 0x01
    def cluster = 0xFC32

    // Get hub EUI
    def hubEui = location.hubs[0]?.zigbeeEui
    if (!hubEui) {
        log.warn "Cannot get hub EUI; binding will fail"
        return
    }
    logDebug "Hub EUI: ${hubEui}"

    // Build ZDO bind command (server -> client)
    // Bind from the Inovelli device (server) to this tracker (client)
    def cmds = []
    cmds += "zdo bind ${inovelliDevice} ${endpoint} ${endpoint} ${String.format('%04X', cluster)} {${hubEui}} {}"

    logDebug "Sending bind command: ${cmds}"
    sendHubCommand(new hubitat.device.HubMultiAction(cmds, hubitat.device.Protocol.ZIGBEE))
}

// ---------------------------
// Parsing
// ---------------------------
def parse(String description) {
    logDebug "parse: ${description}"
    def descMap = zigbee.parseDescriptionAsMap(description)
    if (!descMap) return

    if (descMap.clusterInt == 0xFC32 && descMap.command == "01") {
        parseTargetInfo(descMap.data)
    } else if (debugEnable) {
        logDebug "Unhandled cluster/command: ${descMap.clusterInt} / ${descMap.command} data: ${descMap.data}"
    }
}

// ---------------------------
// Target Info Parser
// ---------------------------
def parseTargetInfo(data) {
    if (!data || data.size() < 1) return

    Integer targetnum = Integer.parseInt(data[0], 16)
    sendEvent(name: "mmwaveTargetCount", value: targetnum, isStateChange: true)

    def targets = []
    def index = 1

    for (int i = 0; i < targetnum; i++) {
        if (data.size() < index + 9) break

        int x = (short)(((Integer.parseInt(data[index+1],16) & 0xFF) << 8) | (Integer.parseInt(data[index],16) & 0xFF))
        index += 2
        int y = (short)(((Integer.parseInt(data[index+1],16) & 0xFF) << 8) | (Integer.parseInt(data[index],16) & 0xFF))
        index += 2
        int z = (short)(((Integer.parseInt(data[index+1],16) & 0xFF) << 8) | (Integer.parseInt(data[index],16) & 0xFF))
        index += 2
        int dop = (short)(((Integer.parseInt(data[index+1],16) & 0xFF) << 8) | (Integer.parseInt(data[index],16) & 0xFF))
        index += 2
        int id = Integer.parseInt(data[index],16)
        index += 1

        logDebug "Target $i → x:$x y:$y z:$z dop:$dop id:$id"
        targets << [i:i, id:id, x:x, y:y, z:z, dop:dop]

        // Individual attributes
        sendEvent(name: "target${i+1}_x", value: x, isStateChange: true)
        sendEvent(name: "target${i+1}_y", value: y, isStateChange: true)
        sendEvent(name: "target${i+1}_z", value: z, isStateChange: true)
        sendEvent(name: "target${i+1}_dop", value: dop, isStateChange: true)
        sendEvent(name: "target${i+1}_id", value: id, isStateChange: true)
    }

    // Fill empty targets
    for (int i = targetnum; i < 4; i++) {
        sendEvent(name: "target${i+1}_x", value: null, isStateChange: true)
        sendEvent(name: "target${i+1}_y", value: null, isStateChange: true)
        sendEvent(name: "target${i+1}_z", value: null, isStateChange: true)
        sendEvent(name: "target${i+1}_dop", value: null, isStateChange: true)
        sendEvent(name: "target${i+1}_id", value: null, isStateChange: true)
    }

    // Full JSON
    def payload = [ts: now(), count: targetnum, targets: targets]
    sendEvent(name: "mmwaveTargets", value: groovy.json.JsonOutput.toJson(payload), isStateChange: true)
}

// ---------------------------
// Helpers
// ---------------------------
def logDebug(msg) {
    if (debugEnable) log.debug "${device.displayName} ${msg}"
}
