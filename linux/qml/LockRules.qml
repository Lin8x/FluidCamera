import QtQml
import FluidCamera

// The texts for the PIN and password rules, the same as on Android: a PIN has 4 to 12 digits, a password 12 to 64 characters.
QtObject {
    function counter(t, pin) {
        const n = [...t].length, min = pin ? 4 : 12, max = pin ? 12 : 64
        const s = pin ? qsTr("%1 / %2 digits").arg(n).arg(max) : qsTr("%1 / %2 characters").arg(n).arg(max)
        return n < min ? s + " · " + qsTr("%1 more").arg(min - n) : s
    }
    function problem(t, pin) {
        switch (Store.call("lock-problem", { kind: pin ? "pin" : "password", secret: t })) {
        case "digits": return qsTr("Digits only")
        case "short": return counter(t, pin)
        case "long": return pin ? qsTr("12 digits at most") : qsTr("64 characters at most")
        case "common": return qsTr("Too common. Pick something harder to guess")
        }
        return ""
    }
}
