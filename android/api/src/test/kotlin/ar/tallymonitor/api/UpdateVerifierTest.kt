package ar.tallymonitor.api

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class UpdateVerifierTest {
    private fun res(name: String): ByteArray = javaClass.classLoader!!.getResourceAsStream("update-fixtures/$name")!!.use { it.readBytes() }
    private val manifest = res("update.json")
    private val sig = String(res("update.json.sig"), Charsets.UTF_8)
    private val key = String(res("test_public_key.b64"), Charsets.UTF_8).trim()

    @Test fun parValidoVerifica() {
        assertTrue(UpdateVerifier.verify(manifest, sig, key))
        assertTrue(UpdateVerifier.verify(manifest, sig.trim() + "\n", key))          // salto de línea final del archivo .sig
        assertTrue(UpdateVerifier.verify(manifest, sig, key + "\n"))
    }

    @Test fun unByteCambiadoSeRechaza() {
        for (i in listOf(0, 10, manifest.size / 2, manifest.size - 1)) {
            val bad = manifest.copyOf()
            bad[i] = (bad[i].toInt() xor 1).toByte()
            assertFalse("byte $i", UpdateVerifier.verify(bad, sig, key))
        }
        assertFalse(UpdateVerifier.verify(manifest + byteArrayOf(10), sig, key))
        assertFalse(UpdateVerifier.verify(manifest.copyOf(manifest.size - 1), sig, key))
        assertFalse(UpdateVerifier.verify(ByteArray(0), sig, key))
    }

    @Test fun firmaTruncadaSeRechaza() {
        val s = sig.trim()
        assertFalse(UpdateVerifier.verify(manifest, s.dropLast(4), key))
        assertFalse(UpdateVerifier.verify(manifest, s.dropLast(1), key))
        assertFalse(UpdateVerifier.verify(manifest, s.take(100), key))
        assertFalse(UpdateVerifier.verify(manifest, s.take(4), key))
    }

    @Test fun firmaMasLargaSeRechaza() {
        assertFalse(UpdateVerifier.verify(manifest, sig.trim() + "AAAA", key))
    }

    @Test fun base64InvalidoSeRechaza() {
        assertFalse(UpdateVerifier.verify(manifest, "!!!no es base64!!!", key))
        assertFalse(UpdateVerifier.verify(manifest, sig.trim().replaceRange(5, 6, "*"), key))
        assertFalse(UpdateVerifier.verify(manifest, sig.trim().replaceRange(5, 6, " "), key))
        assertFalse(UpdateVerifier.verify(manifest, "", key))
        assertFalse(UpdateVerifier.verify(manifest, "   ", key))
    }

    @Test fun firmaDeOtroTextoSeRechaza() {
        val flipped = Base64.getDecoder().decode(sig.trim()).also { it[100] = (it[100].toInt() xor 1).toByte() }
        assertFalse(UpdateVerifier.verify(manifest, Base64.getEncoder().encodeToString(flipped), key))
        val random = ByteArray(384) { (it * 31 + 7).toByte() }
        assertFalse(UpdateVerifier.verify(manifest, Base64.getEncoder().encodeToString(random), key))
        assertFalse(UpdateVerifier.verify(manifest, Base64.getEncoder().encodeToString(ByteArray(384)), key))
    }

    @Test fun firmaValidaDeOtraClaveSeRechaza() {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair()
        val s = Signature.getInstance("SHA256withRSA").apply { initSign(kp.private); update(manifest) }.sign()
        val other = Base64.getEncoder().encodeToString(s)
        assertTrue(UpdateVerifier.verify(manifest, other, Base64.getEncoder().encodeToString(kp.public.encoded)))     // control: sí verifica con SU clave
        assertFalse(UpdateVerifier.verify(manifest, other, key))                                                       // pero no con la de la app
    }

    @Test fun claveVaciaOInvalida() {
        assertFalse(UpdateVerifier.verify(manifest, sig, ""))
        assertFalse(UpdateVerifier.verify(manifest, sig, "   "))
        assertFalse(UpdateVerifier.verify(manifest, sig, "no es base64 !!"))
        assertFalse(UpdateVerifier.verify(manifest, sig, Base64.getEncoder().encodeToString("no soy una clave".toByteArray())))
        assertFalse(UpdateVerifier.verify(manifest, sig, key.dropLast(8)))
        assertFalse(UpdateVerifier.verify(manifest, sig, key.replaceRange(40, 41, "A").let { if (it == key) key.replaceRange(40, 41, "B") else it }))
    }

    @Test fun claveQueNoEsRsaSeRechaza() {
        val ec = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        assertFalse(UpdateVerifier.verify(manifest, sig, Base64.getEncoder().encodeToString(ec.public.encoded)))
    }

    @Test fun claveRsaDebilSeRechaza() {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val s = Signature.getInstance("SHA256withRSA").apply { initSign(kp.private); update(manifest) }.sign()
        assertFalse(UpdateVerifier.verify(manifest, Base64.getEncoder().encodeToString(s), Base64.getEncoder().encodeToString(kp.public.encoded)))
    }

    @Test fun sinConfigurarPorDefecto() {
        assertFalse(UpdateVerifier.isConfigured(""))
        assertFalse(UpdateVerifier.isConfigured("  "))
        assertTrue(UpdateVerifier.isConfigured(key))
        assertFalse(UpdateVerifier.verify(manifest, sig))              // la clave de la app está vacía: nada verifica
    }
}
