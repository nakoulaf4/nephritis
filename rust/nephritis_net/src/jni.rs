//! Zero-dependency JNI entry point for direct ByteBuffer network codec calls.
//! Uses standard JNINativeInterface_ slots (JDK 1.4+):
//!   230 = GetDirectBufferAddress
//!   231 = GetDirectBufferCapacity
use std::ffi::c_void;
use std::panic::{catch_unwind, AssertUnwindSafe};

use crate::{nephritis_net_v1, PROBE};

pub type JniEnvPtr = *mut *const *const c_void;
pub type JClass = *mut c_void;
pub type JObject = *mut c_void;

const SLOT_GET_DIRECT_BUFFER_ADDRESS: usize = 230;
const SLOT_GET_DIRECT_BUFFER_CAPACITY: usize = 231;

#[inline]
unsafe fn direct_slice_ptr(env: JniEnvPtr, buf: JObject, pos: i32, len: i32) -> Option<*mut u8> {
    if pos < 0 || len < 0 {
        return None;
    }
    if len == 0 {
        return Some(std::ptr::null_mut());
    }
    if env.is_null() || (*env).is_null() || buf.is_null() {
        return None;
    }
    let vtable = *env;
    let get_addr: unsafe extern "system" fn(JniEnvPtr, JObject) -> *mut c_void =
        std::mem::transmute(*vtable.add(SLOT_GET_DIRECT_BUFFER_ADDRESS));
    let get_cap: unsafe extern "system" fn(JniEnvPtr, JObject) -> i64 =
        std::mem::transmute(*vtable.add(SLOT_GET_DIRECT_BUFFER_CAPACITY));
    let addr = get_addr(env, buf);
    if addr.is_null() {
        return None;
    }
    let cap = get_cap(env, buf);
    let end = (pos as i64).checked_add(len as i64)?;
    if cap < 0 || end > cap {
        return None;
    }
    Some((addr as *mut u8).add(pos as usize))
}

/// JNI entry point for `me.nakoulaf4.nephritis.network.NetworkNative.callNative`.
///
/// # Safety
/// Must be called by a valid JVM adhering to the JNI specification with direct `ByteBuffer`
/// arguments whose backing allocations remain live for the synchronous duration of this call.
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub unsafe extern "system" fn Java_me_nakoulaf4_nephritis_network_NetworkNative_callNative(
    env: JniEnvPtr,
    _cls: JClass,
    op: i32,
    input: JObject,
    input_pos: i32,
    input_len: i32,
    output: JObject,
    output_pos: i32,
    output_len: i32,
    extra: JObject,
    extra_pos: i32,
    extra_len: i32,
) -> i32 {
    if op == 0 {
        return PROBE;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let Some(src) = direct_slice_ptr(env, input, input_pos, input_len) else {
            return -1;
        };
        let Some(dst) = direct_slice_ptr(env, output, output_pos, output_len) else {
            return -1;
        };
        let Some(aux) = direct_slice_ptr(env, extra, extra_pos, extra_len) else {
            return -1;
        };
        nephritis_net_v1(
            op,
            src as *const u8,
            input_len,
            dst,
            output_len,
            aux,
            extra_len,
        )
    }))
    .unwrap_or(-1)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{DECRYPT, ENCRYPT, UNZSTD, ZLIB, ZSTD};
    use std::ptr;

    struct FakeDirectBuf {
        ptr: *mut u8,
        cap: i64,
    }

    unsafe extern "system" fn fake_get_addr(_env: JniEnvPtr, obj: JObject) -> *mut c_void {
        if obj.is_null() {
            return ptr::null_mut();
        }
        (*(obj as *const FakeDirectBuf)).ptr as *mut c_void
    }

    unsafe extern "system" fn fake_get_cap(_env: JniEnvPtr, obj: JObject) -> i64 {
        if obj.is_null() {
            return -1;
        }
        (*(obj as *const FakeDirectBuf)).cap
    }

    fn make_vtable() -> Vec<*const c_void> {
        let mut table = vec![ptr::null(); 240];
        table[SLOT_GET_DIRECT_BUFFER_ADDRESS] = fake_get_addr as *const c_void;
        table[SLOT_GET_DIRECT_BUFFER_CAPACITY] = fake_get_cap as *const c_void;
        table
    }

    #[test]
    fn jni_probe_offsets_bounds_and_roundtrip() {
        let vtable = make_vtable();
        let mut vtable_ptr = vtable.as_ptr();
        let env: JniEnvPtr = &mut vtable_ptr;

        unsafe {
            assert_eq!(
                Java_me_nakoulaf4_nephritis_network_NetworkNative_callNative(
                    ptr::null_mut(),
                    ptr::null_mut(),
                    0,
                    ptr::null_mut(),
                    0,
                    0,
                    ptr::null_mut(),
                    0,
                    0,
                    ptr::null_mut(),
                    0,
                    0,
                ),
                PROBE
            );

            // Non-zero offsets into larger backing buffers (mimics Netty internalNioBuffer)
            let mut src_backing = vec![0xAAu8; 64];
            let payload = b"\x04\x11\x22\x33\x44\x04\x11\x22\x33\x44";
            src_backing[7..7 + payload.len()].copy_from_slice(payload);
            let mut dst_backing = vec![0xBBu8; 256];
            let mut dec_backing = vec![0xCCu8; 256];
            let mut aux_backing = vec![0u8; 64];

            let mut src_buf = FakeDirectBuf {
                ptr: src_backing.as_mut_ptr(),
                cap: src_backing.len() as i64,
            };
            let mut dst_buf = FakeDirectBuf {
                ptr: dst_backing.as_mut_ptr(),
                cap: dst_backing.len() as i64,
            };
            let mut dec_buf = FakeDirectBuf {
                ptr: dec_backing.as_mut_ptr(),
                cap: dec_backing.len() as i64,
            };
            let mut aux_buf = FakeDirectBuf {
                ptr: aux_backing.as_mut_ptr(),
                cap: aux_backing.len() as i64,
            };

            let src_obj = &mut src_buf as *mut FakeDirectBuf as JObject;
            let dst_obj = &mut dst_buf as *mut FakeDirectBuf as JObject;
            let dec_obj = &mut dec_buf as *mut FakeDirectBuf as JObject;
            let aux_obj = &mut aux_buf as *mut FakeDirectBuf as JObject;

            // ZLIB with non-zero positions
            let zlen = Java_me_nakoulaf4_nephritis_network_NetworkNative_callNative(
                env,
                ptr::null_mut(),
                ZLIB,
                src_obj,
                7,
                payload.len() as i32,
                dst_obj,
                13,
                128,
                ptr::null_mut(),
                0,
                0,
            );
            assert!(zlen > 0);
            assert_eq!(dst_backing[12], 0xBB);

            // ZSTD pack + UNZSTD unpack with non-zero positions
            let packed = Java_me_nakoulaf4_nephritis_network_NetworkNative_callNative(
                env,
                ptr::null_mut(),
                ZSTD,
                src_obj,
                7,
                payload.len() as i32,
                dst_obj,
                11,
                128,
                ptr::null_mut(),
                0,
                0,
            );
            assert!(packed > 0);

            let unpacked = Java_me_nakoulaf4_nephritis_network_NetworkNative_callNative(
                env,
                ptr::null_mut(),
                UNZSTD,
                dst_obj,
                11,
                packed,
                dec_obj,
                5,
                payload.len() as i32,
                aux_obj,
                4,
                16,
            );
            assert_eq!(unpacked, payload.len() as i32);
            assert_eq!(dec_backing[4], 0xCC);
            assert_eq!(&dec_backing[5..5 + payload.len()], payload);
            assert_eq!(aux_backing[3], 0);
            // Index has 2 big-endian offsets (1, 6) followed by 2 big-endian lengths (4, 4)
            assert_eq!(u32::from_be_bytes(aux_backing[4..8].try_into().unwrap()), 1);
            assert_eq!(
                u32::from_be_bytes(aux_backing[8..12].try_into().unwrap()),
                6
            );
            assert_eq!(
                u32::from_be_bytes(aux_backing[12..16].try_into().unwrap()),
                4
            );
            assert_eq!(
                u32::from_be_bytes(aux_backing[16..20].try_into().unwrap()),
                4
            );

            // ENCRYPT + DECRYPT with non-zero positions for src, dst, and key/iv aux
            let mut key_iv_backing = vec![0xEEu8; 48];
            for (i, b) in key_iv_backing[9..41].iter_mut().enumerate() {
                *b = (i as u8).wrapping_mul(7).wrapping_add(3);
            }
            let mut key_buf = FakeDirectBuf {
                ptr: key_iv_backing.as_mut_ptr(),
                cap: key_iv_backing.len() as i64,
            };
            let key_obj = &mut key_buf as *mut FakeDirectBuf as JObject;

            let enc = Java_me_nakoulaf4_nephritis_network_NetworkNative_callNative(
                env,
                ptr::null_mut(),
                ENCRYPT,
                src_obj,
                7,
                payload.len() as i32,
                dst_obj,
                21,
                payload.len() as i32,
                key_obj,
                9,
                32,
            );
            assert_eq!(enc, payload.len() as i32);
            assert_ne!(&dst_backing[21..21 + payload.len()], payload);

            let dec = Java_me_nakoulaf4_nephritis_network_NetworkNative_callNative(
                env,
                ptr::null_mut(),
                DECRYPT,
                dst_obj,
                21,
                payload.len() as i32,
                dec_obj,
                19,
                payload.len() as i32,
                key_obj,
                9,
                32,
            );
            assert_eq!(dec, payload.len() as i32);
            assert_eq!(&dec_backing[19..19 + payload.len()], payload);
            assert_eq!(dec_backing[18], 0xCC);

            // Out-of-bounds and negative positions rejected safely
            assert_eq!(
                Java_me_nakoulaf4_nephritis_network_NetworkNative_callNative(
                    env,
                    ptr::null_mut(),
                    ZLIB,
                    src_obj,
                    60,
                    10,
                    dst_obj,
                    0,
                    64,
                    ptr::null_mut(),
                    0,
                    0,
                ),
                -1
            );
            assert_eq!(
                Java_me_nakoulaf4_nephritis_network_NetworkNative_callNative(
                    env,
                    ptr::null_mut(),
                    ZLIB,
                    src_obj,
                    -1,
                    4,
                    dst_obj,
                    0,
                    64,
                    ptr::null_mut(),
                    0,
                    0,
                ),
                -1
            );
            // Overlapping src and dst rejected safely
            assert_eq!(
                Java_me_nakoulaf4_nephritis_network_NetworkNative_callNative(
                    env,
                    ptr::null_mut(),
                    ZLIB,
                    dst_obj,
                    0,
                    16,
                    dst_obj,
                    8,
                    64,
                    ptr::null_mut(),
                    0,
                    0,
                ),
                -1
            );
        }
    }
}
