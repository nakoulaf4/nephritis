//! Standalone comparison of the two library adapters. Includes per-call setup and copy.
use aes::cipher::KeyIvInit;
use ghast_protocol::crypto::Cfb8Decryptor;
use std::{hint::black_box, time::Instant};

const KEY: [u8; 16] = [0x32; 16];
const IV: [u8; 16] = [0x1c; 16];
const ROUNDS: usize = 9;
const WARM: usize = 4;

fn serial(src: &[u8], dst: &mut [u8], key: &[u8; 16], iv: &[u8; 16]) {
    cfb8::Decryptor::<aes::Aes128>::new_from_slices(key, iv)
        .unwrap()
        .decrypt_b2b(src, dst)
        .unwrap();
}

fn batch(src: &[u8], dst: &mut [u8], key: &[u8; 16], iv: &[u8; 16]) {
    dst.copy_from_slice(src);
    Cfb8Decryptor::with_iv(key, iv).decrypt(dst);
}

fn main() {
    println!("bytes,round,serial_ns_per_op,batched_ns_per_op");
    for size in [8192usize, 65536, 262144, 524288] {
        let repeat = (2 << 20) / size;
        let plain: Vec<u8> = (0..size).map(|i| i.wrapping_mul(97) as u8).collect();
        let mut cipher = plain.clone();
        cfb8::Encryptor::<aes::Aes128>::new_from_slices(&KEY, &IV)
            .unwrap()
            .encrypt(&mut cipher);
        let mut dst = vec![0u8; size];
        for step in 0..(WARM + ROUNDS) {
            let mut elapsed = [0u128; 2];
            for offset in 0..2 {
                let id = (offset + step) % 2;
                let adapter = [serial, batch][id];
                let start = Instant::now();
                for _ in 0..repeat {
                    adapter(
                        black_box(&cipher),
                        black_box(&mut dst),
                        black_box(&KEY),
                        black_box(&IV),
                    );
                    black_box(&dst);
                }
                elapsed[id] = start.elapsed().as_nanos() / repeat as u128;
                assert_eq!(plain, dst);
            }
            if step >= WARM {
                println!("{},{},{},{}", size, step - WARM + 1, elapsed[0], elapsed[1]);
            }
        }
    }
}
