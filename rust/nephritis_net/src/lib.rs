//! Synchronous network codecs. No JVM objects, callbacks, worker threads or retained pointers.
use aes::cipher::KeyIvInit;
use ghast_protocol::crypto::Cfb8Decryptor;
use libdeflater::{CompressionLvl, Compressor};
use std::{cell::RefCell, panic::catch_unwind, slice};

mod batch;
mod chunks;
mod columns;
mod jni;

const MAX_IO: usize = 9 << 20;
const PROBE: i32 = 0x4e500001;
const ZLIB: i32 = 1;
const ZSTD: i32 = 2;
const LZ4: i32 = 3;
const UNZSTD: i32 = 4;
const UNLZ4: i32 = 5;
const ENCRYPT: i32 = 6;
const DECRYPT: i32 = 7;
const ENTITY_ZSTD: i32 = 8;
const ENTITY_LZ4: i32 = 9;
const CLASSIFIED_ZSTD: i32 = 10;
const CLASSIFIED_LZ4: i32 = 11;
const CHUNK_ZLIB: i32 = 12;
const CHUNK_ZSTD: i32 = 13;
const CHUNK_LZ4: i32 = 14;

thread_local! {
    static DEFLATER: RefCell<Compressor> = RefCell::new(Compressor::new(CompressionLvl::new(5).unwrap()));
}

fn process(op: i32, src: &[u8], dst: &mut [u8], aux: &mut [u8]) -> Option<usize> {
    match op {
        CHUNK_ZLIB | CHUNK_ZSTD | CHUNK_LZ4 => {
            let base = match op {
                CHUNK_ZLIB => ZLIB,
                CHUNK_ZSTD => ZSTD,
                _ => LZ4,
            };
            chunks::encode(op, src, dst, |out| process(base, src, out, &mut []))
        }
        ZLIB => DEFLATER.with(|c| c.borrow_mut().zlib_compress(src, dst).ok()),
        ZSTD | LZ4 | ENTITY_ZSTD | ENTITY_LZ4 | CLASSIFIED_ZSTD | CLASSIFIED_LZ4 => batch::pack(
            src,
            dst,
            matches!(op, LZ4 | ENTITY_LZ4 | CLASSIFIED_LZ4),
            match op {
                ENTITY_ZSTD | ENTITY_LZ4 => columns::Mode::Protocol775,
                CLASSIFIED_ZSTD | CLASSIFIED_LZ4 => columns::Mode::Classified,
                _ => columns::Mode::Plain,
            },
        ),
        UNZSTD | UNLZ4 => batch::unpack(src, dst, aux, op == UNLZ4),
        ENCRYPT | DECRYPT if aux.len() == 32 && dst.len() == src.len() => {
            // Stateless across calls. Java commits feedback only after a complete write.
            let (key, iv) = aux.split_at(16);
            if op == ENCRYPT {
                cfb8::Encryptor::<aes::Aes128>::new_from_slices(key, iv)
                    .ok()?
                    .encrypt_b2b(src, dst)
                    .ok()?;
            } else {
                // Ghast works in place. Keep the original ciphertext intact for
                // Java's next feedback window and for a possible JCE fallback.
                let mut decoder = Cfb8Decryptor::with_iv(key.try_into().ok()?, iv.try_into().ok()?);
                dst.copy_from_slice(src);
                decoder.decrypt(dst);
            }
            Some(src.len())
        }
        _ => None,
    }
}

fn overlaps(a: usize, len: usize, b: usize, size: usize) -> bool {
    len != 0 && size != 0 && a < b.saturating_add(size) && b < a.saturating_add(len)
}

/// Synchronous C ABI entry point per batch or large buffer. Returns -1 on failure.
///
/// # Safety
/// The caller owns three disjoint, live, initialized byte ranges for the duration
/// of this call. Destination and auxiliary buffers must be exclusively writable.
/// The auxiliary range can be empty. The ABI probe does not inspect any pointer.
#[no_mangle]
pub unsafe extern "C" fn nephritis_net_v1(
    op: i32,
    src: *const u8,
    len: i32,
    dst: *mut u8,
    cap: i32,
    aux: *mut u8,
    size: i32,
) -> i32 {
    if op == 0 {
        return PROBE;
    }
    let (n, m, k) = (len as usize, cap as usize, size as usize);
    if !(1..=MAX_IO).contains(&n)
        || !(1..=MAX_IO).contains(&m)
        || k > batch::MAX_PACKETS * 8
        || src.is_null()
        || dst.is_null()
        || (k != 0 && aux.is_null())
        || overlaps(src as usize, n, dst as usize, m)
        || overlaps(src as usize, n, aux as usize, k)
        || overlaps(dst as usize, m, aux as usize, k)
    {
        return -1;
    }
    catch_unwind(|| {
        // SAFETY: ranges checked above; lifetime and valid allocations are the caller's obligation.
        let (input, output, extra) = unsafe {
            (
                slice::from_raw_parts(src, n),
                slice::from_raw_parts_mut(dst, m),
                if k == 0 {
                    &mut [][..]
                } else {
                    slice::from_raw_parts_mut(aux, k)
                },
            )
        };
        process(op, input, output, extra)
    })
    .ok()
    .flatten()
    .map_or(-1, |n| n as i32)
}

#[cfg(test)]
mod tests;
