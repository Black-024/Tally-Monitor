"""Verificación de firmas RSA PKCS#1 v1.5 con SHA-256 en Python puro (sin dependencias).

Solo VERIFICA. Clave pública = DER «SubjectPublicKeyInfo» (X.509) de una clave RSA. Estricto: DER mínimo y sin
bytes sobrantes, módulo >= 2048 bits, firma de EXACTAMENTE la longitud del módulo y comparación en tiempo constante.
"""
from __future__ import annotations

import base64
import binascii
import hashlib
import hmac

MIN_MODULUS_BITS = 2048
_OID_RSA_ENCRYPTION = bytes.fromhex("2a864886f70d010101")                  # 1.2.840.113549.1.1.1
_SHA256_PREFIX = bytes.fromhex("3031300d060960864801650304020105000420")   # DigestInfo de SHA-256


class RsaKeyError(ValueError):
    pass


def _read(buf: bytes, pos: int, tag: int) -> tuple[bytes, int]:
    """Lee un elemento DER con la etiqueta esperada. Devuelve (contenido, posición siguiente)."""
    if pos + 2 > len(buf) or buf[pos] != tag:
        raise RsaKeyError("DER inesperado")
    first = buf[pos + 1]
    pos += 2
    if first < 0x80:
        length = first
    else:
        n = first & 0x7F
        if n == 0 or n > 4 or pos + n > len(buf):
            raise RsaKeyError("longitud DER inválida")     # también descarta la forma indefinida (0x80)
        raw = buf[pos:pos + n]
        if raw[0] == 0:
            raise RsaKeyError("longitud DER no mínima")
        length = int.from_bytes(raw, "big")
        if length < 0x80:
            raise RsaKeyError("longitud DER no mínima")
        pos += n
    if pos + length > len(buf):
        raise RsaKeyError("DER truncado")
    return buf[pos:pos + length], pos + length


def _uint(content: bytes) -> int:
    if not content or content[0] & 0x80:
        raise RsaKeyError("entero DER inválido")
    if len(content) > 1 and content[0] == 0 and not content[1] & 0x80:
        raise RsaKeyError("entero DER no mínimo")
    return int.from_bytes(content, "big")


def parse_public_key(der: bytes) -> tuple[int, int]:
    """DER SubjectPublicKeyInfo (rsaEncryption) -> (n, e). Lanza RsaKeyError si algo no es exactamente lo esperado."""
    if not isinstance(der, (bytes, bytearray)):
        raise RsaKeyError("clave inválida")
    der = bytes(der)
    body, end = _read(der, 0, 0x30)
    if end != len(der):
        raise RsaKeyError("bytes sobrantes")
    algo, pos = _read(body, 0, 0x30)
    bits, pos = _read(body, pos, 0x03)
    if pos != len(body):
        raise RsaKeyError("bytes sobrantes")
    oid, apos = _read(algo, 0, 0x06)
    if oid != _OID_RSA_ENCRYPTION:
        raise RsaKeyError("no es RSA")
    nul, apos = _read(algo, apos, 0x05)
    if nul or apos != len(algo):
        raise RsaKeyError("parámetros inesperados")
    if not bits or bits[0] != 0:
        raise RsaKeyError("BIT STRING inválido")
    seq, end2 = _read(bits[1:], 0, 0x30)
    if end2 != len(bits) - 1:
        raise RsaKeyError("bytes sobrantes")
    n_raw, p = _read(seq, 0, 0x02)
    e_raw, p = _read(seq, p, 0x02)
    if p != len(seq):
        raise RsaKeyError("bytes sobrantes")
    n, e = _uint(n_raw), _uint(e_raw)
    if n.bit_length() < MIN_MODULUS_BITS or n % 2 == 0:
        raise RsaKeyError("módulo demasiado corto")
    if e < 3 or e % 2 == 0 or e >= n:
        raise RsaKeyError("exponente inválido")
    return n, e


def parse_public_key_b64(text: str) -> tuple[int, int]:
    try:
        der = base64.b64decode("".join((text or "").split()), validate=True)
    except (binascii.Error, ValueError):
        raise RsaKeyError("base64 inválido") from None
    if not der:
        raise RsaKeyError("clave vacía")
    return parse_public_key(der)


def verify_sha256_pkcs1v15(key: tuple[int, int], message: bytes, signature: bytes) -> bool:
    """True solo si `signature` es una firma PKCS#1 v1.5 / SHA-256 válida de `message`."""
    try:
        n, e = key
        k = (n.bit_length() + 7) // 8
        if not isinstance(signature, (bytes, bytearray)) or len(signature) != k:
            return False
        s = int.from_bytes(signature, "big")
        if s >= n:
            return False
        em = pow(s, e, n).to_bytes(k, "big")
        t = _SHA256_PREFIX + hashlib.sha256(message).digest()
        expected = b"\x00\x01" + b"\xff" * (k - len(t) - 3) + b"\x00" + t
        return hmac.compare_digest(em, expected)
    except Exception:  # noqa: BLE001 - cualquier problema = firma no válida
        return False


def verify_b64(public_key_b64: str, message: bytes, signature_b64: str | bytes) -> bool:
    """Atajo estricto: clave y firma en base64. Cualquier defecto (vacía, mal formada, no coincide) -> False."""
    try:
        key = parse_public_key_b64(public_key_b64)
        sig_text = signature_b64.decode("ascii") if isinstance(signature_b64, (bytes, bytearray)) else signature_b64
        sig = base64.b64decode("".join(sig_text.split()), validate=True)
    except (RsaKeyError, binascii.Error, ValueError, UnicodeDecodeError, AttributeError):
        return False
    return verify_sha256_pkcs1v15(key, message, sig)
