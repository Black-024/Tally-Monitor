"""Verificación RSA PKCS#1 v1.5 / SHA-256 en Python puro, con los fixtures firmados con la clave de PRUEBA."""
import base64
from pathlib import Path

import pytest

from tally_monitor.core import rsa_verify as R

FIX = Path(__file__).resolve().parents[1] / "fixtures" / "update"
KEY = (FIX / "test_public_key.b64").read_text().strip()
MANIFEST = (FIX / "update.json").read_bytes()
SIG = (FIX / "update.json.sig").read_text().strip()


def test_accepts_fixture_pair():
    assert R.verify_b64(KEY, MANIFEST, SIG)
    assert R.verify_b64(KEY, MANIFEST, SIG + "\n")                  # salto de línea final de un archivo de texto
    assert R.verify_b64(KEY, MANIFEST, SIG.encode("ascii"))
    n, e = R.parse_public_key_b64(KEY)
    assert n.bit_length() == 3072 and e == 65537


@pytest.mark.parametrize("idx", [0, 10, len(MANIFEST) // 2, len(MANIFEST) - 1])
def test_one_changed_byte_in_json_is_rejected(idx):
    bad = bytearray(MANIFEST)
    bad[idx] ^= 0x01
    assert not R.verify_b64(KEY, bytes(bad), SIG)


def test_extra_or_missing_bytes_rejected():
    assert not R.verify_b64(KEY, MANIFEST + b"\n", SIG)
    assert not R.verify_b64(KEY, MANIFEST[:-1], SIG)
    assert not R.verify_b64(KEY, b"", SIG)


def test_truncated_or_extended_signature_rejected():
    raw = base64.b64decode(SIG)
    for bad in (raw[:-1], raw[1:], raw + b"\x00", b"\x00" + raw, raw[:10], b""):
        assert not R.verify_b64(KEY, MANIFEST, base64.b64encode(bad).decode())


def test_signature_with_flipped_bit_rejected():
    raw = bytearray(base64.b64decode(SIG))
    raw[-1] ^= 1
    assert not R.verify_b64(KEY, MANIFEST, base64.b64encode(bytes(raw)).decode())


def test_signature_not_below_modulus():
    n, e = R.parse_public_key_b64(KEY)
    k = (n.bit_length() + 7) // 8
    assert not R.verify_sha256_pkcs1v15((n, e), MANIFEST, n.to_bytes(k, "big"))          # s == n
    assert not R.verify_sha256_pkcs1v15((n, e), MANIFEST, b"\xff" * k)


@pytest.mark.parametrize("sig", ["", "!!!no-es-base64!!!", "AAAA====", SIG[:-3] + "$$$", SIG[:100] + " x y " + SIG[100:] + "*"])
def test_invalid_base64_signature_rejected(sig):
    assert not R.verify_b64(KEY, MANIFEST, sig)


@pytest.mark.parametrize("key", ["", "   ", "###", "AAAA", base64.b64encode(b"\x30\x00").decode(), KEY[:-8],
                                 KEY + "AAAA", base64.b64encode(base64.b64decode(KEY) + b"\x00").decode()])
def test_empty_or_invalid_public_key_rejected(key):
    assert not R.verify_b64(key, MANIFEST, SIG)
    with pytest.raises(R.RsaKeyError):
        R.parse_public_key_b64(key)


def test_non_rsa_oid_rejected():
    der = bytearray(base64.b64decode(KEY))
    i = der.index(bytes.fromhex("2a864886f70d010101"))
    der[i + 8] = 0x02                                                        # rsaEncryption -> otro OID
    with pytest.raises(R.RsaKeyError):
        R.parse_public_key(bytes(der))


def test_other_key_signature_rejected():
    pytest.importorskip("cryptography")
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import padding, rsa
    other = rsa.generate_private_key(65537, 3072)
    sig = other.sign(MANIFEST, padding.PKCS1v15(), hashes.SHA256())
    assert not R.verify_b64(KEY, MANIFEST, base64.b64encode(sig).decode())
    # y, como control, su propia clave pública sí la acepta (el verificador no depende de la clave de prueba)
    der = other.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
    assert R.verify_b64(base64.b64encode(der).decode(), MANIFEST, base64.b64encode(sig).decode())


def test_pss_and_other_hash_signatures_rejected():
    pytest.importorskip("cryptography")
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import padding, rsa
    priv = rsa.generate_private_key(65537, 2048)
    der = priv.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
    key = base64.b64encode(der).decode()
    pss = priv.sign(MANIFEST, padding.PSS(padding.MGF1(hashes.SHA256()), 32), hashes.SHA256())
    sha1 = priv.sign(MANIFEST, padding.PKCS1v15(), hashes.SHA1())
    sha512 = priv.sign(MANIFEST, padding.PKCS1v15(), hashes.SHA512())
    for s in (pss, sha1, sha512):
        assert not R.verify_b64(key, MANIFEST, base64.b64encode(s).decode())
    ok = priv.sign(MANIFEST, padding.PKCS1v15(), hashes.SHA256())
    assert R.verify_b64(key, MANIFEST, base64.b64encode(ok).decode())          # 2048 bits es el mínimo aceptado


def test_modulus_below_2048_bits_rejected():
    pytest.importorskip("cryptography")
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import padding, rsa
    try:
        priv = rsa.generate_private_key(65537, 1024)
    except ValueError:
        pytest.skip("esta versión de cryptography no genera claves de 1024 bits")
    der = priv.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
    sig = priv.sign(MANIFEST, padding.PKCS1v15(), hashes.SHA256())
    assert not R.verify_b64(base64.b64encode(der).decode(), MANIFEST, base64.b64encode(sig).decode())
    with pytest.raises(R.RsaKeyError):
        R.parse_public_key(der)
