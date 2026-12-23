// SPDX-License-Identifier: GPL-3.0-or-later
import AVFoundation
import UIKit

/// Short plucked notes made here from numbers, so no sound file comes along. They follow the silent switch.
@MainActor enum Sounds {
    static var on = true
    private static var made: [String: AVAudioPlayer] = [:]

    static func tap() { play("tap", [(1318.5, 0.045)], 0.16) }
    static func toggle(_ on: Bool) { play(on ? "on" : "off", on ? [(880, 0.05), (1318.5, 0.07)] : [(880, 0.05), (587.3, 0.07)], 0.2) }
    static func room() { play("room", [(659.3, 0.05), (987.8, 0.08)], 0.16) }
    static func done() { play("done", [(784, 0.07), (987.8, 0.07), (1318.5, 0.14)], 0.2) }
    static func no() { play("no", [(311.1, 0.09), (233.1, 0.13)], 0.2) }

    private static func play(_ name: String, _ notes: [(Double, Double)], _ loud: Float) {
        guard on, !AVAudioSession.sharedInstance().secondaryAudioShouldBeSilencedHint else { return }
        if made[name] == nil { made[name] = try? AVAudioPlayer(data: wave(notes)) }
        guard let p = made[name] else { return }
        if AVAudioSession.sharedInstance().category == .soloAmbient { try? AVAudioSession.sharedInstance().setCategory(.ambient, options: .mixWithOthers) }
        p.volume = loud; p.currentTime = 0; p.play()
    }
    private static func wave(_ notes: [(Double, Double)]) -> Data {
        let rate = 44_100.0; var out: [Int16] = []
        for (pitch, long) in notes {
            let n = Int(long * rate)
            for i in 0..<n {
                let t = Double(i) / rate, s = 2 * abs(2 * (t * pitch - (t * pitch + 0.5).rounded(.down))) - 1
                out.append(Int16(s * min(1, Double(i) / 90) * exp(-5 * Double(i) / Double(n)) * 24_000))
            }
        }
        var d = Data()
        func put<T: FixedWidthInteger>(_ v: T) { withUnsafeBytes(of: v.littleEndian) { d.append(contentsOf: $0) } }
        d.append(contentsOf: Array("RIFF".utf8)); put(UInt32(36 + out.count * 2)); d.append(contentsOf: Array("WAVEfmt ".utf8)); put(UInt32(16)); put(UInt16(1)); put(UInt16(1))
        put(UInt32(rate)); put(UInt32(rate * 2)); put(UInt16(2)); put(UInt16(16)); d.append(contentsOf: Array("data".utf8)); put(UInt32(out.count * 2)); out.forEach(put)
        return d
    }
}
