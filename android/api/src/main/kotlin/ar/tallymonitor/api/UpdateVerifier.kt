package ar.tallymonitor.api

import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Verificación ESTRICTA de la firma del manifiesto de actualización (ACTUALIZACIONES_SPEC §2).
 * RSA, PKCS#1 v1.5 con SHA-256 («SHA256withRSA»); clave pública en base64 del DER SubjectPublicKeyInfo (X.509).
 * Pura (sin red ni Android). Ante CUALQUIER problema devuelve false: nunca lanza y nunca explica por qué.
 */
object UpdateVerifier {
    /** Por debajo de esto una clave RSA no se considera segura (la real es de 3072 bits). */
    private const val MIN_MODULUS_BITS = 2048

    /** La clave incluida en la app; vacía = el aviso de versión nueva está «sin configurar». */
    fun isConfigured(publicKeyB64: String = UpdateKey.PUBLIC_KEY_B64): Boolean = publicKeyB64.isNotBlank()

    /**
     * @param manifest los BYTES EXACTOS de update.json
     * @param signatureB64 el texto de update.json.sig (base64, una línea; se admite un salto de línea final)
     * @param publicKeyB64 por defecto, la clave de la app ([UpdateKey]); las pruebas pasan la suya
     */
    fun verify(manifest: ByteArray, signatureB64: String, publicKeyB64: String = UpdateKey.PUBLIC_KEY_B64): Boolean {
        return try {
            val keyText = publicKeyB64.trim()
            val sigText = signatureB64.trim()
            if (keyText.isEmpty() || sigText.isEmpty()) return false
            val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(keyText))) as? RSAPublicKey ?: return false
            val bits = key.modulus.bitLength()
            if (bits < MIN_MODULUS_BITS) return false
            val sig = Base64.getDecoder().decode(sigText)            // estricto: rechaza caracteres ajenos al alfabeto base64
            if (sig.size != (bits + 7) / 8) return false                // la firma debe medir lo mismo que el módulo
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(key)
            verifier.update(manifest)
            verifier.verify(sig)
        } catch (e: Exception) {
            false                                                            // base64 inválido, clave mal formada, firma rota, etc.
        }
    }
}
