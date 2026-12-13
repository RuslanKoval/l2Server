use blowfish::BlowfishLE;
use byteorder::{ByteOrder, LittleEndian};
use cipher::{generic_array::GenericArray, BlockDecrypt, BlockEncrypt, KeyInit};
use rand::rngs::OsRng;
use rsa::traits::{PrivateKeyParts, PublicKeyParts};
use rsa::{BigUint, RsaPrivateKey};

pub const STATIC_BLOWFISH_KEY: [u8; 16] = [
    0x6b, 0x60, 0xcb, 0x5b, 0x82, 0xce, 0x90, 0xb1,
    0xcc, 0x2b, 0x6c, 0x55, 0x6c, 0x6c, 0x6c, 0x6c,
];

pub const GS_INITIAL_BLOWFISH_KEY: &[u8] = b"_;v.]05-31!|+-%xT!^[$\x00";

#[derive(Clone)]
pub struct L2Blowfish {
    cipher: BlowfishLE,
}

impl L2Blowfish {
    pub fn new(key: &[u8]) -> Self {
        let cipher = BlowfishLE::new_from_slice(key).expect("invalid blowfish key length");
        Self { cipher }
    }

    pub fn encrypt_in_place(&self, data: &mut [u8]) {
        for chunk in data.chunks_exact_mut(8) {
            let block = GenericArray::from_mut_slice(chunk);
            self.cipher.encrypt_block(block);
        }
    }

    pub fn decrypt_in_place(&self, data: &mut [u8]) {
        for chunk in data.chunks_exact_mut(8) {
            let block = GenericArray::from_mut_slice(chunk);
            self.cipher.decrypt_block(block);
        }
    }
}

pub fn verify_checksum(raw: &[u8]) -> bool {
    if (raw.len() & 3) != 0 || raw.len() <= 4 {
        return false;
    }
    let count = raw.len() - 4;
    let mut chksum: u32 = 0;
    for chunk in raw[..count].chunks_exact(4) {
        chksum ^= LittleEndian::read_u32(chunk);
    }
    let expected = LittleEndian::read_u32(&raw[count..]);
    chksum == expected
}

pub fn append_checksum(raw: &mut [u8]) {
    let count = raw.len() - 4;
    let mut chksum: u32 = 0;
    for chunk in raw[..count].chunks_exact(4) {
        chksum ^= LittleEndian::read_u32(chunk);
    }
    LittleEndian::write_u32(&mut raw[count..], chksum);
}

pub fn enc_xor_pass(raw: &mut [u8], mut key: u32) {
    let stop = raw.len() - 8;
    let mut pos = 4;
    while pos < stop {
        let mut edx = LittleEndian::read_u32(&raw[pos..pos + 4]);
        key = key.wrapping_add(edx);
        edx ^= key;
        LittleEndian::write_u32(&mut raw[pos..pos + 4], edx);
        pos += 4;
    }
    LittleEndian::write_u32(&mut raw[pos..pos + 4], key);
}

#[derive(Clone)]
pub struct ScrambledRsaPair {
    pub private_key: RsaPrivateKey,
    pub raw_modulus: [u8; 128],
    pub scrambled_modulus: [u8; 128],
}

impl ScrambledRsaPair {
    pub fn generate() -> Self {
        let private_key = RsaPrivateKey::new(&mut OsRng, 1024).expect("RSA keygen failed");
        let n_bytes = private_key.n().to_bytes_be();
        let mut raw_modulus = [0u8; 128];
        let copy_len = n_bytes.len().min(128);
        raw_modulus[128 - copy_len..].copy_from_slice(&n_bytes[n_bytes.len() - copy_len..]);
        let scrambled_modulus = scramble_modulus(raw_modulus);
        Self {
            private_key,
            raw_modulus,
            scrambled_modulus,
        }
    }

    pub fn decrypt_nopadding(&self, ciphertext: &[u8]) -> [u8; 128] {
        let c = BigUint::from_bytes_be(ciphertext);
        let m = c.modpow(self.private_key.d(), self.private_key.n());
        let m_bytes = m.to_bytes_be();
        let mut out = [0u8; 128];
        let copy_len = m_bytes.len().min(128);
        out[128 - copy_len..].copy_from_slice(&m_bytes[m_bytes.len() - copy_len..]);
        out
    }
}

fn scramble_modulus(mut m: [u8; 128]) -> [u8; 128] {
    for i in 0..4 {
        m.swap(i, 0x4d + i);
    }
    for i in 0..0x40 {
        m[i] ^= m[0x40 + i];
    }
    for i in 0..4 {
        m[0x0d + i] ^= m[0x34 + i];
    }
    for i in 0..0x40 {
        m[0x40 + i] ^= m[i];
    }
    m
}
