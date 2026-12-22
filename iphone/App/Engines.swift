// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation
import FonebrewCore
import UIKit

/// llama.cpp through the app's own bridge (Llama/fb_llama.cpp).
final class Llama: NSObject, LlamaHost {
    static let shared = Llama()

    func load(path: String, context: Int32) -> Int64 {
        #if targetEnvironment(simulator)
        let gpu = false
        #else
        // A model loaded while the app isn't in front runs on the processor, which iOS lets work there.
        let gpu = DispatchQueue.main.sync { MainActor.assumeIsolated { UIApplication.shared.applicationState != .background } }
        #endif
        return fb_load(path, context, gpu)
    }
    func free(handle: Int64) { fb_free(handle) }
    func stop(handle: Int64) { fb_stop(handle) }
    func count(handle: Int64, text: String) -> Int32 { fb_count(handle, text, Int32(text.utf8.count)) }

    func generate(handle: Int64, roles: [String], contents: [String], ask: LlamaAsk, onPiece: LlamaPieces) -> String? {
        let words = [ask.loadPath, ask.savePath, ask.grammar].map { $0.map { strdup($0) } ?? nil }
        let r = roles.map { UnsafePointer<CChar>(strdup($0)) }, c = contents.map { UnsafePointer<CChar>(strdup($0)) }
        defer { (words + r.map { UnsafeMutablePointer(mutating: $0) } + c.map { UnsafeMutablePointer(mutating: $0) }).forEach { Foundation.free($0) } }
        let a = fb_ask(temperature: ask.temperature, top_p: ask.topP, min_p: ask.minP, repeat_penalty: ask.repeatPenalty, top_k: ask.topK, max_tokens: ask.maxTokens,
                       load_path: words[0], save_path: words[1], grammar: words[2])
        let who = Unmanaged.passRetained(Taker(onPiece)); defer { who.release() }
        let wrong = fb_generate(handle, r, c, Int32(r.count), a, who.toOpaque()) { who, text, length, logprob, entropy in
            guard let who, let text else { return }
            let bytes = UnsafeRawBufferPointer(start: text, count: Int(length))
            Unmanaged<Taker>.fromOpaque(who).takeUnretainedValue().to.piece(text: String(decoding: bytes, as: UTF8.self), logprob: logprob, entropy: entropy)
        }
        guard let wrong else { return nil }
        defer { fb_release(wrong) }
        return String(cString: wrong)
    }
    private final class Taker { let to: LlamaPieces; init(_ to: LlamaPieces) { self.to = to } }
}

/// Signs loops with Ed25519. The key's seed stays in the Keychain and only passes through here.
final class Signer: NSObject, SignHost {
    static let shared = Signer()
    func publicKey(seed: Data) -> Data { (try? Curve25519.Signing.PrivateKey(rawRepresentation: seed).publicKey.rawRepresentation) ?? Data() }
    func sign(seed: Data, message: Data) -> Data { (try? Curve25519.Signing.PrivateKey(rawRepresentation: seed).signature(for: message)) ?? Data() }
    func holds(publicKey: Data, message: Data, signature: Data) -> Bool { (try? Curve25519.Signing.PublicKey(rawRepresentation: publicKey).isValidSignature(signature, for: message)) ?? false }
}
