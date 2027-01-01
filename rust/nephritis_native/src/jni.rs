use std::ffi::c_void;
use std::panic::{catch_unwind, AssertUnwindSafe};

use crate::{
    nephritis_aabb_filter, nephritis_compute_cramming,
    nephritis_simd_level, nephritis_simd_select, MAX_ENTITIES,
    STRIDE_IN, STRIDE_OUT,
};

pub type JniEnvPtr = *mut *const *const c_void;
pub type JClass = *mut c_void;
pub type JObject = *mut c_void;
pub type JArray = *mut c_void;
type JBoolean = u8;
type JInt = i32;
type JLong = i64;
type JFloat = f32;
type JSize = i32;

const SLOT_GET_ARRAY_LENGTH: usize = 171;
const SLOT_GET_PRIMITIVE_ARRAY_CRITICAL: usize = 222;
const SLOT_RELEASE_PRIMITIVE_ARRAY_CRITICAL: usize = 223;
const SLOT_GET_DIRECT_BUFFER_ADDRESS: usize = 230;
const SLOT_GET_DIRECT_BUFFER_CAPACITY: usize = 231;

const JNI_COMMIT_AND_FREE: JInt = 0;
const JNI_ABORT: JInt = 2;

#[inline]
unsafe fn get_array_length(env: JniEnvPtr, array: JArray) -> Option<usize> {
    if env.is_null() || (*env).is_null() || array.is_null() {
        return None;
    }
    let vtable = *env;
    let get_len: unsafe extern "system" fn(JniEnvPtr, JArray) -> JSize =
        std::mem::transmute(*vtable.add(SLOT_GET_ARRAY_LENGTH));
    let len = get_len(env, array);
    if len < 0 {
        None
    } else {
        Some(len as usize)
    }
}

struct CriticalArray {
    env: JniEnvPtr,
    array: JArray,
    ptr: *mut c_void,
    mode: JInt,
    release_fn: unsafe extern "system" fn(JniEnvPtr, JArray, *mut c_void, JInt),
}

impl CriticalArray {
    #[inline]
    unsafe fn acquire(env: JniEnvPtr, array: JArray, mode: JInt) -> Option<Self> {
        if env.is_null() || (*env).is_null() || array.is_null() {
            return None;
        }
        let vtable = *env;
        let get_fn: unsafe extern "system" fn(JniEnvPtr, JArray, *mut JBoolean) -> *mut c_void =
            std::mem::transmute(*vtable.add(SLOT_GET_PRIMITIVE_ARRAY_CRITICAL));
        let release_fn: unsafe extern "system" fn(JniEnvPtr, JArray, *mut c_void, JInt) =
            std::mem::transmute(*vtable.add(SLOT_RELEASE_PRIMITIVE_ARRAY_CRITICAL));
        let ptr = get_fn(env, array, std::ptr::null_mut());
        if ptr.is_null() {
            return None;
        }
        Some(Self {
            env,
            array,
            ptr,
            mode,
            release_fn,
        })
    }
}

impl Drop for CriticalArray {
    #[inline]
    fn drop(&mut self) {
        unsafe {
            (self.release_fn)(self.env, self.array, self.ptr, self.mode);
        }
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_computeCramming(
    env: JniEnvPtr,
    _cls: JClass,
    request: JArray,
    result: JArray,
    count: JInt,
) {
    if count <= 0 || count as usize > MAX_ENTITIES {
        return;
    }
    let n = count as usize;
    let Some(req_len) = get_array_length(env, request) else { return; };
    let Some(res_len) = get_array_length(env, result) else { return; };
    let Some(need_req) = n.checked_mul(STRIDE_IN) else { return; };
    let Some(need_res) = n.checked_mul(STRIDE_OUT) else { return; };
    if req_len < need_req || res_len < need_res {
        return;
    }
    let _ = catch_unwind(AssertUnwindSafe(|| {
        let Some(req) = CriticalArray::acquire(env, request, JNI_ABORT) else { return; };
        let Some(res) = CriticalArray::acquire(env, result, JNI_COMMIT_AND_FREE) else { return; };
        if req.ptr == res.ptr {
            return;
        }
        nephritis_compute_cramming(req.ptr as *const f64, res.ptr as *mut f64, count);
    }));
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_aabbFilter(
    env: JniEnvPtr,
    _cls: JClass,
    planes: JArray,
    query: JArray,
    hits: JArray,
    count: JInt,
) -> JInt {
    if count < 0 {
        return -1;
    }
    let Some(planes_len) = get_array_length(env, planes) else { return -1; };
    let Some(query_len) = get_array_length(env, query) else { return -1; };
    let Some(hits_len) = get_array_length(env, hits) else { return -1; };
    if query_len < 8 {
        return -1;
    }
    match catch_unwind(AssertUnwindSafe(|| {
        let Some(p) = CriticalArray::acquire(env, planes, JNI_ABORT) else { return -1; };
        let Some(q) = CriticalArray::acquire(env, query, JNI_ABORT) else { return -1; };
        let Some(h) = CriticalArray::acquire(env, hits, JNI_COMMIT_AND_FREE) else { return -1; };
        let q_ptr = q.ptr as *const f64;
        let stride_f = *q_ptr.add(6);
        let cap_f = *q_ptr.add(7);
        if !stride_f.is_finite()
            || stride_f.fract() != 0.0
            || stride_f < count as f64
            || stride_f > i32::MAX as f64
        {
            return -1;
        }
        let Some(need_planes) = (stride_f as usize).checked_mul(6) else { return -1; };
        if need_planes > planes_len {
            return -1;
        }
        if !cap_f.is_finite()
            || cap_f.fract() != 0.0
            || cap_f < 0.0
            || cap_f > hits_len as f64
            || cap_f > i32::MAX as f64
        {
            return -1;
        }
        nephritis_aabb_filter(p.ptr as *const f64, q_ptr, h.ptr as *mut i32, count)
    })) {
        Ok(found) => found,
        Err(_) => -1,
    }
}

#[inline]
unsafe fn get_direct_buffer(env: JniEnvPtr, buf: JObject) -> Option<(*mut u8, usize)> {
    if env.is_null() || (*env).is_null() || buf.is_null() {
        return None;
    }
    let vtable = *env;
    let get_addr: unsafe extern "system" fn(JniEnvPtr, JObject) -> *mut c_void =
        std::mem::transmute(*vtable.add(SLOT_GET_DIRECT_BUFFER_ADDRESS));
    let get_cap: unsafe extern "system" fn(JniEnvPtr, JObject) -> JLong =
        std::mem::transmute(*vtable.add(SLOT_GET_DIRECT_BUFFER_CAPACITY));
    let ptr = get_addr(env, buf);
    let cap = get_cap(env, buf);
    if ptr.is_null() || cap < 0 {
        return None;
    }
    Some((ptr as *mut u8, cap as usize))
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_directBufferAddress(
    env: JniEnvPtr,
    _cls: JClass,
    buf: JObject,
) -> JLong {
    match get_direct_buffer(env, buf) {
        Some((ptr, _)) => ptr as usize as JLong,
        None => 0,
    }
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub unsafe extern "system" fn Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_soaTickBatch(
    env: JniEnvPtr,
    _cls: JClass,
    hot_buf: JObject,
    cold_buf: JObject,
    grid_buf: JObject,
    players_buf: JObject,
    count: JInt,
    player_count: JInt,
    stride: JInt,
    table_size: JInt,
    max_players: JInt,
    cell_size: JFloat,
    move_pad: JFloat,
    sleep_dist_sq: JFloat,
    batch_flags: JInt,
) -> JInt {
    if count < 0 || player_count < 0 || stride <= 0 || table_size <= 0 || max_players < 0 {
        return -1;
    }
    let Some((hot_ptr, hot_cap)) = get_direct_buffer(env, hot_buf) else { return -10; };
    let Some((cold_ptr, cold_cap)) = get_direct_buffer(env, cold_buf) else { return -11; };
    let Some((grid_ptr, grid_cap)) = get_direct_buffer(env, grid_buf) else { return -12; };
    let (players_ptr, players_cap) = if player_count > 0 {
        match get_direct_buffer(env, players_buf) {
            Some(v) => (v.0 as *const u8, v.1),
            None => return -13,
        }
    } else {
        (std::ptr::null(), 0)
    };
    match catch_unwind(AssertUnwindSafe(|| {
        crate::soa::tick_batch(
            hot_ptr as *const u8,
            hot_cap,
            cold_ptr,
            cold_cap,
            grid_ptr,
            grid_cap,
            players_ptr,
            players_cap,
            count as usize,
            player_count as usize,
            stride as usize,
            table_size as usize,
            max_players as usize,
            cell_size,
            move_pad,
            sleep_dist_sq,
            batch_flags as u32,
        )
    })) {
        Ok(rc) => rc,
        Err(_) => -99,
    }
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub unsafe extern "system" fn Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_soaQueryAabb(
    env: JniEnvPtr,
    _cls: JClass,
    grid_buf: JObject,
    min_x: JFloat,
    min_y: JFloat,
    min_z: JFloat,
    max_x: JFloat,
    max_y: JFloat,
    max_z: JFloat,
    req_mask: JInt,
    exc_mask: JInt,
    hits_buf: JObject,
    hits_cap: JInt,
) -> JInt {
    if hits_cap < 0 {
        return -1;
    }
    let Some((grid_ptr, grid_cap)) = get_direct_buffer(env, grid_buf) else { return -1; };
    let Some((hits_ptr, hits_bytes)) = get_direct_buffer(env, hits_buf) else { return -1; };
    let max_hits = hits_bytes / 4;
    let cap = (hits_cap as usize).min(max_hits);
    match catch_unwind(AssertUnwindSafe(|| {
        crate::soa::query_aabb(
            grid_ptr as *const u8,
            grid_cap,
            min_x,
            min_y,
            min_z,
            max_x,
            max_y,
            max_z,
            req_mask as u32,
            exc_mask as u32,
            hits_ptr as *mut i32,
            cap,
        )
    })) {
        Ok(found) => found,
        Err(_) => -1,
    }
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub unsafe extern "system" fn Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_soaQueryAabbPtr(
    _env: JniEnvPtr,
    _cls: JClass,
    grid_addr: JLong,
    grid_cap: JInt,
    min_x: JFloat,
    min_y: JFloat,
    min_z: JFloat,
    max_x: JFloat,
    max_y: JFloat,
    max_z: JFloat,
    req_mask: JInt,
    exc_mask: JInt,
    hits_addr: JLong,
    hits_cap: JInt,
) -> JInt {
    if grid_addr == 0 || hits_addr == 0 || grid_cap <= 0 || hits_cap < 0 {
        return -1;
    }
    match catch_unwind(AssertUnwindSafe(|| {
        crate::soa::query_aabb(
            grid_addr as usize as *const u8,
            grid_cap as usize,
            min_x,
            min_y,
            min_z,
            max_x,
            max_y,
            max_z,
            req_mask as u32,
            exc_mask as u32,
            hits_addr as usize as *mut i32,
            hits_cap as usize,
        )
    })) {
        Ok(found) => found,
        Err(_) => -1,
    }
}

#[no_mangle]
pub extern "system" fn Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_simdLevel(
    _env: JniEnvPtr,
    _cls: JClass,
) -> JInt {
    nephritis_simd_level()
}

#[no_mangle]
pub extern "system" fn Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_simdSelect(
    _env: JniEnvPtr,
    _cls: JClass,
    requested: JInt,
) -> JInt {
    nephritis_simd_select(requested)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicI32, Ordering};

    struct MockArray {
        ptr: *mut c_void,
        len: i32,
        fail_acquire: bool,
    }

    static ACQUIRES: AtomicI32 = AtomicI32::new(0);
    static RELEASES: AtomicI32 = AtomicI32::new(0);
    static LAST_MODE: AtomicI32 = AtomicI32::new(-1);

    unsafe extern "system" fn mock_get_len(_env: JniEnvPtr, arr: JArray) -> JSize {
        (*(arr as *const MockArray)).len
    }

    unsafe extern "system" fn mock_acquire(
        _env: JniEnvPtr,
        arr: JArray,
        _is_copy: *mut JBoolean,
    ) -> *mut c_void {
        let m = &*(arr as *const MockArray);
        if m.fail_acquire {
            return std::ptr::null_mut();
        }
        ACQUIRES.fetch_add(1, Ordering::SeqCst);
        m.ptr
    }

    unsafe extern "system" fn mock_release(
        _env: JniEnvPtr,
        _arr: JArray,
        _carray: *mut c_void,
        mode: JInt,
    ) {
        LAST_MODE.store(mode, Ordering::SeqCst);
        RELEASES.fetch_add(1, Ordering::SeqCst);
    }

    fn make_vtable() -> [*const c_void; 234] {
        let mut vt = [std::ptr::null::<c_void>(); 234];
        vt[SLOT_GET_ARRAY_LENGTH] = mock_get_len as *const c_void;
        vt[SLOT_GET_PRIMITIVE_ARRAY_CRITICAL] = mock_acquire as *const c_void;
        vt[SLOT_RELEASE_PRIMITIVE_ARRAY_CRITICAL] = mock_release as *const c_void;
        vt
    }

    #[test]
    fn jni_wrappers_validate_bounds_aliasing_and_release_cleanly() {
        let _guard = crate::simd::test_lock();
        let vt = make_vtable();
        let mut vt_ptr: *const *const c_void = vt.as_ptr();
        let env: JniEnvPtr = &mut vt_ptr;
        let cls: JClass = std::ptr::null_mut();

        let acq0 = ACQUIRES.load(Ordering::SeqCst);
        let rel0 = RELEASES.load(Ordering::SeqCst);

        let mut req = [
            1.0, 1.0, 0.0, 0.0, 0.5, 0.0, 1.0, 1.0,
            2.0, 1.0, 0.1, 0.0, 0.5, 0.0, 1.0, 2.0,
        ];
        let mut res = [0.0; 8];
        let mut req_arr = MockArray { ptr: req.as_mut_ptr() as *mut c_void, len: req.len() as i32, fail_acquire: false };
        let mut res_arr = MockArray { ptr: res.as_mut_ptr() as *mut c_void, len: res.len() as i32, fail_acquire: false };
        unsafe {
            Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_computeCramming(
                env, cls, &mut req_arr as *mut _ as JArray, &mut res_arr as *mut _ as JArray, 2,
            );
        }
        assert_eq!(res[0], 1.0);
        assert_eq!(res[4], 2.0);
        assert_eq!(res[3], 1.0);
        assert_eq!(res[7], 1.0);
        assert!(res[1] < 0.0 && res[5] > 0.0);

        let mut aliased = req;
        let mut aliased_arr = MockArray { ptr: aliased.as_mut_ptr() as *mut c_void, len: aliased.len() as i32, fail_acquire: false };
        unsafe {
            Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_computeCramming(
                env, cls, &mut aliased_arr as *mut _ as JArray, &mut aliased_arr as *mut _ as JArray, 2,
            );
        }
        assert_eq!(aliased, req);

        let stride = 8usize;
        let mut planes = vec![0.0; 6 * stride];
        planes[0 * stride] = 0.0; planes[1 * stride] = 0.0; planes[2 * stride] = 0.0;
        planes[3 * stride] = 1.0; planes[4 * stride] = 1.0; planes[5 * stride] = 1.0;
        let mut query = [0.0, 0.0, 0.0, 1.0, 1.0, 1.0, stride as f64, 8.0];
        let mut hits = [0i32; 8];
        let mut p_arr = MockArray { ptr: planes.as_mut_ptr() as *mut c_void, len: planes.len() as i32, fail_acquire: false };
        let mut q_arr = MockArray { ptr: query.as_mut_ptr() as *mut c_void, len: query.len() as i32, fail_acquire: false };
        let mut h_arr = MockArray { ptr: hits.as_mut_ptr() as *mut c_void, len: hits.len() as i32, fail_acquire: false };
        let found = unsafe {
            Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_aabbFilter(
                env, cls,
                &mut p_arr as *mut _ as JArray,
                &mut q_arr as *mut _ as JArray,
                &mut h_arr as *mut _ as JArray,
                1,
            )
        };
        assert_eq!(found, 1);
        assert_eq!(hits[0], 0);

        query[6] = 1000.0;
        let bad_stride = unsafe {
            Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_aabbFilter(
                env, cls,
                &mut p_arr as *mut _ as JArray,
                &mut q_arr as *mut _ as JArray,
                &mut h_arr as *mut _ as JArray,
                1,
            )
        };
        assert_eq!(bad_stride, -1);

        query[6] = stride as f64;
        assert_eq!(query[6], stride as f64);
        h_arr.fail_acquire = true;
        let fail_oom = unsafe {
            Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_aabbFilter(
                env, cls,
                &mut p_arr as *mut _ as JArray,
                &mut q_arr as *mut _ as JArray,
                &mut h_arr as *mut _ as JArray,
                1,
            )
        };
        assert_eq!(fail_oom, -1);

        let null_found = unsafe {
            Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_aabbFilter(
                std::ptr::null_mut(), cls, std::ptr::null_mut(), std::ptr::null_mut(), std::ptr::null_mut(), 1,
            )
        };
        assert_eq!(null_found, -1);

        let acq_delta = ACQUIRES.load(Ordering::SeqCst) - acq0;
        let rel_delta = RELEASES.load(Ordering::SeqCst) - rel0;
        assert!(acq_delta >= 8);
        assert_eq!(acq_delta, rel_delta);

        let lvl = Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_simdLevel(env, cls);
        assert!((0..=3).contains(&lvl));
        assert_eq!(Java_me_nakoulaf4_nephritis_nativebridge_RustJniNative_simdSelect(env, cls, 99), -1);
    }
}
