#![allow(clippy::missing_safety_doc)]

mod aabb;
mod cramming;
mod jni;
mod simd;

pub(crate) const FLAG_PUSHABLE: u32 = 1 << 0;
pub(crate) const FLAG_VEHICLE: u32 = 1 << 1;
pub(crate) const FLAG_PASSENGER: u32 = 1 << 2;
pub(crate) const FLAG_NO_PHYSICS: u32 = 1 << 3;

pub(crate) const MAX_ENTITIES: usize = 2048;
const BUCKETS: usize = 8192;
pub(crate) const MIN_CONTACT: f64 = 0.01;
pub(crate) const PUSH_SCALE: f64 = 0.05;
pub(crate) const MIN_CELL_SIZE: f64 = 2.0;
pub(crate) const STRIDE_IN: usize = 8;
pub(crate) const STRIDE_OUT: usize = 4;

#[derive(Clone, Copy)]
struct CellEntry {
    key: i64,
    head: i32,
}

impl CellEntry {
    const EMPTY: Self = Self { key: 0, head: -1 };
}

#[inline]
fn hash_key(key: i64) -> usize {
    let mut x = key as u64;
    x ^= x >> 33;
    x = x.wrapping_mul(0xff51afd7ed558ccdu64);
    x ^= x >> 33;
    x = x.wrapping_mul(0xc4ceb9fe1a85ec53u64);
    x ^= x >> 33;
    x as usize & (BUCKETS - 1)
}

#[inline]
fn cell_key(x: i32, z: i32) -> i64 {
    ((z as i64) << 32) ^ (x as u32 as i64)
}

fn find_cell(cells: &mut [CellEntry; BUCKETS], key: i64, create: bool) -> Option<usize> {
    let mut slot = hash_key(key);
    for _ in 0..BUCKETS {
        let cell = cells[slot];
        if cell.head == -1 {
            if !create {
                return None;
            }
            cells[slot] = CellEntry { key, head: -1 };
            return Some(slot);
        }
        if cell.key == key {
            return Some(slot);
        }
        slot = (slot + 1) & (BUCKETS - 1);
    }
    None
}

#[inline]
fn cell_coord(value: f64, size: f64) -> i32 {
    (value / size).floor() as i32
}

#[no_mangle]
pub unsafe extern "C" fn nephritis_compute_cramming(
    request: *const f64,
    result: *mut f64,
    count: i32,
) {
    if request.is_null() || result.is_null() || count <= 0 || count as usize > MAX_ENTITIES {
        return;
    }
    let n = count as usize;
    let input = std::slice::from_raw_parts(request, n * STRIDE_IN);
    let output = std::slice::from_raw_parts_mut(result, n * STRIDE_OUT);

    if cramming::compute(input, output, n) {
        return;
    }
    cramming_scalar(input, output, n);
}

#[inline]
fn is_valid_cramming_entity(input: &[f64], i: usize) -> bool {
    let b = i * STRIDE_IN;
    let flags_f = input[b + 1];
    if !flags_f.is_finite() || ((flags_f as u32) & FLAG_NO_PHYSICS) != 0 {
        return false;
    }
    let x = input[b + 2];
    let z = input[b + 3];
    let half = input[b + 4];
    let min_y = input[b + 5];
    let max_y = input[b + 6];
    let root = input[b + 7];
    x.is_finite()
        && z.is_finite()
        && half.is_finite()
        && half >= 0.0
        && min_y.is_finite()
        && max_y.is_finite()
        && min_y <= max_y
        && root.is_finite()
}

pub(crate) fn cramming_scalar(input: &[f64], output: &mut [f64], n: usize) {
    for i in 0..n {
        let id = input[i * STRIDE_IN];
        output[i * STRIDE_OUT] = if id.is_finite() { id } else { 0.0 };
        output[i * STRIDE_OUT + 1] = 0.0;
        output[i * STRIDE_OUT + 2] = 0.0;
        output[i * STRIDE_OUT + 3] = 0.0;
    }

    let mut max_half = 0.0f64;
    for i in 0..n {
        if is_valid_cramming_entity(input, i) {
            max_half = max_half.max(input[i * STRIDE_IN + 4]);
        }
    }
    let cell_size = (2.0 * max_half).max(MIN_CELL_SIZE);

    let mut cells = [CellEntry::EMPTY; BUCKETS];
    let mut next = [-1i32; MAX_ENTITIES];

    for i in 0..n {
        if !is_valid_cramming_entity(input, i) {
            continue;
        }
        let base = i * STRIDE_IN;
        let cx = cell_coord(input[base + 2], cell_size);
        let cz = cell_coord(input[base + 3], cell_size);
        let key = cell_key(cx, cz);
        let Some(slot) = find_cell(&mut cells, key, true) else { return; };
        next[i] = cells[slot].head;
        cells[slot].head = i as i32;
    }

    for i in 0..n {
        if !is_valid_cramming_entity(input, i) {
            continue;
        }
        let base_a = i * STRIDE_IN;
        let flags_a = input[base_a + 1] as u32;
        let x_a = input[base_a + 2];
        let z_a = input[base_a + 3];
        let half_a = input[base_a + 4];
        let min_y_a = input[base_a + 5];
        let max_y_a = input[base_a + 6];
        let root_a = input[base_a + 7] as i64;
        let cx = cell_coord(x_a, cell_size);
        let cz = cell_coord(z_a, cell_size);

        for ox in -1..=1 {
            for oz in -1..=1 {
                let key = cell_key(cx.wrapping_add(ox), cz.wrapping_add(oz));
                let Some(slot) = find_cell(&mut cells, key, false) else { continue; };
                let mut j = cells[slot].head;
                while j >= 0 {
                    let j_usize = j as usize;
                    if j_usize > i {
                        let base_b = j_usize * STRIDE_IN;
                        let flags_b = input[base_b + 1] as u32;
                        if (flags_b & FLAG_NO_PHYSICS) == 0 {
                            let root_b = input[base_b + 7] as i64;
                            if root_a != root_b {
                                let dx = input[base_b + 2] - x_a;
                                let dz = input[base_b + 3] - z_a;
                                let half_sum = half_a + input[base_b + 4];
                                if dx.abs() < half_sum
                                    && dz.abs() < half_sum
                                    && min_y_a < input[base_b + 6]
                                    && input[base_b + 5] < max_y_a
                                {
                                    let push_b = (flags_b & FLAG_PUSHABLE) != 0;
                                    let passenger_b = (flags_b & FLAG_PASSENGER) != 0;
                                    let push_a = (flags_a & FLAG_PUSHABLE) != 0;
                                    let passenger_a = (flags_a & FLAG_PASSENGER) != 0;
                                    if push_b && !passenger_b {
                                        output[i * STRIDE_OUT + 3] += 1.0;
                                    }
                                    if push_a && !passenger_a {
                                        output[j_usize * STRIDE_OUT + 3] += 1.0;
                                    }

                                    let f = dx.abs().max(dz.abs());
                                    if f >= MIN_CONTACT {
                                        let sqrt_f = f.sqrt();
                                        let dn = dx / sqrt_f;
                                        let en = dz / sqrt_f;
                                        let g = (1.0 / sqrt_f).min(1.0);
                                        let pdx = dn * g * PUSH_SCALE;
                                        let pdz = en * g * PUSH_SCALE;
                                        if pdx.is_finite() && pdz.is_finite() {
                                            if push_a && (flags_a & FLAG_VEHICLE) == 0 {
                                                output[i * STRIDE_OUT + 1] -= pdx;
                                                output[i * STRIDE_OUT + 2] -= pdz;
                                            }
                                            if push_b && (flags_b & FLAG_VEHICLE) == 0 {
                                                output[j_usize * STRIDE_OUT + 1] += pdx;
                                                output[j_usize * STRIDE_OUT + 2] += pdz;
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    j = next[j_usize];
                }
            }
        }
    }
}

pub(crate) const RBFS_MAX_NODES: usize = 32768;
pub(crate) const RBFS_STRIDE: usize = 9;

#[no_mangle]
pub unsafe extern "C" fn nephritis_compute_redstone_bfs(
    request: *const f64,
    result: *mut f64,
    count: i32,
) {
    if request.is_null() || result.is_null() || count <= 0 || count as usize > RBFS_MAX_NODES {
        return;
    }

    let n = count as usize;
    let input = std::slice::from_raw_parts(request, n * RBFS_STRIDE);
    let output = std::slice::from_raw_parts_mut(result, n);

    for i in 0..n {
        let p = input[i * RBFS_STRIDE];
        output[i] = if p.is_finite() { p.clamp(0.0, 15.0) } else { 0.0 };
    }

    let mut queue = Vec::with_capacity(n);
    let mut head = 0usize;
    for i in 0..n {
        if output[i] > 0.0 {
            queue.push(i as i32);
        }
    }

    while head < queue.len() {
        let source = queue[head] as usize;
        head += 1;
        let next_power = output[source] as i32 - 1;
        if next_power <= 0 {
            continue;
        }

        let base = source * RBFS_STRIDE;
        for edge in 0..8 {
            let raw_target = input[base + 1 + edge];
            if !raw_target.is_finite() { continue; }
            let target = raw_target as i32;
            if target < 0 || target as usize >= n {
                continue;
            }
            let target_index = target as usize;
            if (next_power as f64) > output[target_index] {
                output[target_index] = next_power as f64;
                queue.push(target);
            }
        }
    }
}

#[no_mangle]
pub extern "C" fn nephritis_simd_level() -> i32 {
    simd::active()
}

#[no_mangle]
pub extern "C" fn nephritis_simd_select(requested: i32) -> i32 {
    simd::select(requested)
}

#[no_mangle]
pub unsafe extern "C" fn nephritis_aabb_filter(
    planes: *const f64,
    query: *const f64,
    hits: *mut i32,
    count: i32,
) -> i32 {
    if planes.is_null() || query.is_null() || hits.is_null() || count < 0 {
        return -1;
    }
    let q = std::slice::from_raw_parts(query, 8);
    let stride_value = q[6];
    let capacity_value = q[7];
    if !(stride_value >= 0.0 && stride_value <= i32::MAX as f64)
        || !(capacity_value >= 0.0 && capacity_value <= i32::MAX as f64)
    {
        return -1;
    }
    let stride = stride_value as usize;
    let capacity = capacity_value as usize;
    let count = count as usize;
    if count > stride {
        return -1;
    }
    let bounds = [q[0], q[1], q[2], q[3], q[4], q[5]];
    aabb::filter(planes, stride, count, &bounds, hits, capacity)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cramming_scalar_extreme_coords_wrapping_does_not_panic() {
        let input = [

            1.0, FLAG_PUSHABLE as f64, 1e12, 1e12, 0.5, 0.0, 1.0, 1.0,
            2.0, FLAG_PUSHABLE as f64, 1e12 + 0.1, 1e12, 0.5, 0.0, 1.0, 2.0,

            3.0, FLAG_PUSHABLE as f64, -1e12, -1e12, 0.5, 0.0, 1.0, 3.0,
            4.0, FLAG_PUSHABLE as f64, -1e12 - 0.1, -1e12, 0.5, 0.0, 1.0, 4.0,
        ];
        let mut output = [0.0f64; 4 * STRIDE_OUT];
        cramming_scalar(&input, &mut output, 4);

        for v in &output {
            assert!(v.is_finite(), "non-finite output: {v}");
        }
        assert_eq!(output[3], 1.0);
        assert_eq!(output[STRIDE_OUT + 3], 1.0);
        assert!((output[1] + output[STRIDE_OUT + 1]).abs() < 1e-12);

        assert_eq!(output[2 * STRIDE_OUT + 3], 1.0);
        assert_eq!(output[3 * STRIDE_OUT + 3], 1.0);
        assert!((output[2 * STRIDE_OUT + 1] + output[3 * STRIDE_OUT + 1]).abs() < 1e-12);
    }

    #[test]
    fn cramming_scalar_filters_non_finite_and_invalid_inputs() {
        let _guard = simd::test_lock();
        simd::select(simd::detect());
        let input = [

            10.0, FLAG_PUSHABLE as f64, 0.0, 0.0, 0.5, 0.0, 1.0, 10.0,

            20.0, FLAG_PUSHABLE as f64, 0.1, 0.0, 0.5, 0.0, 1.0, 20.0,

            f64::NAN, FLAG_PUSHABLE as f64, f64::NAN, 0.0, 0.5, 0.0, 1.0, 30.0,

            40.0, FLAG_PUSHABLE as f64, 0.0, 0.0, f64::INFINITY, 0.0, 1.0, 40.0,

            50.0, FLAG_PUSHABLE as f64, 0.0, 0.0, -1.0, 0.0, 1.0, 50.0,

            60.0, FLAG_PUSHABLE as f64, 0.0, 0.0, 0.5, 2.0, 1.0, 60.0,

            70.0, f64::NAN, 0.0, 0.0, 0.5, 0.0, 1.0, 70.0,

            80.0, (FLAG_PUSHABLE | FLAG_NO_PHYSICS) as f64, 0.05, 0.0, 0.5, 0.0, 1.0, 80.0,
        ];
        let count = 8usize;
        let mut output = [0.0f64; 8 * STRIDE_OUT];
        unsafe {
            nephritis_compute_cramming(input.as_ptr(), output.as_mut_ptr(), count as i32);
        }

        for v in &output {
            assert!(v.is_finite(), "non-finite output: {v}");
        }

        assert_eq!(output[2 * STRIDE_OUT], 0.0);
        for idx in 2..count {
            assert_eq!(output[idx * STRIDE_OUT + 1], 0.0);
            assert_eq!(output[idx * STRIDE_OUT + 2], 0.0);
            assert_eq!(output[idx * STRIDE_OUT + 3], 0.0);
        }

        let expected_pdx = 0.1f64.sqrt() * PUSH_SCALE;
        assert_eq!(output[0], 10.0);
        assert_eq!(output[STRIDE_OUT], 20.0);
        assert_eq!(output[3], 1.0);
        assert_eq!(output[STRIDE_OUT + 3], 1.0);
        assert!((output[1] + expected_pdx).abs() < 1e-12);
        assert!((output[STRIDE_OUT + 1] - expected_pdx).abs() < 1e-12);
    }

    #[cfg(target_arch = "x86_64")]
    #[test]
    fn cramming_simd_matches_scalar_on_poisoned_fields() {
        let _guard = simd::test_lock();
        let max_level = simd::detect();
        assert!(max_level >= simd::LEVEL_SSE2, "expected at least SSE2 on x86_64");

        let cases: [(&str, [f64; 3 * STRIDE_IN]); 6] = [
            (
                "nan_id_only",
                [
                    f64::NAN, FLAG_PUSHABLE as f64, 0.0, 0.0, 0.5, 0.0, 1.0, 1.0,
                    2.0, FLAG_PUSHABLE as f64, 0.1, 0.0, 0.5, 0.0, 1.0, 2.0,
                    3.0, FLAG_PUSHABLE as f64, 10.0, 0.0, 0.5, 0.0, 1.0, 3.0,
                ],
            ),
            (
                "inf_id_only",
                [
                    f64::INFINITY, FLAG_PUSHABLE as f64, 0.0, 0.0, 0.5, 0.0, 1.0, 1.0,
                    2.0, FLAG_PUSHABLE as f64, 0.1, 0.0, 0.5, 0.0, 1.0, 2.0,
                    f64::NEG_INFINITY, FLAG_PUSHABLE as f64, 10.0, 0.0, 0.5, 0.0, 1.0, 3.0,
                ],
            ),
            (
                "nan_flags_only",
                [
                    1.0, f64::NAN, 0.0, 0.0, 0.5, 0.0, 1.0, 1.0,
                    2.0, FLAG_PUSHABLE as f64, 0.1, 0.0, 0.5, 0.0, 1.0, 2.0,
                    3.0, FLAG_PUSHABLE as f64, 0.15, 0.0, 0.5, 0.0, 1.0, 3.0,
                ],
            ),
            (
                "neg_inf_flags_only",
                [
                    1.0, f64::NEG_INFINITY, 0.0, 0.0, 0.5, 0.0, 1.0, 1.0,
                    2.0, FLAG_PUSHABLE as f64, 0.1, 0.0, 0.5, 0.0, 1.0, 2.0,
                    3.0, FLAG_PUSHABLE as f64, 0.15, 0.0, 0.5, 0.0, 1.0, 3.0,
                ],
            ),
            (
                "negative_half_only",
                [
                    1.0, FLAG_PUSHABLE as f64, 0.0, 0.0, -0.5, 0.0, 1.0, 1.0,
                    2.0, FLAG_PUSHABLE as f64, 0.1, 0.0, 0.5, 0.0, 1.0, 2.0,
                    3.0, FLAG_PUSHABLE as f64, 0.15, 0.0, 0.5, 0.0, 1.0, 3.0,
                ],
            ),
            (
                "inverted_y_only",
                [
                    1.0, FLAG_PUSHABLE as f64, 0.0, 0.0, 0.5, 2.0, 1.0, 1.0,
                    2.0, FLAG_PUSHABLE as f64, 0.1, 0.0, 0.5, 0.0, 3.0, 2.0,
                    3.0, FLAG_PUSHABLE as f64, 0.15, 0.0, 0.5, 0.0, 3.0, 3.0,
                ],
            ),
        ];

        for (label, input) in cases {
            let n = 3usize;
            let mut expected = [0.0f64; 3 * STRIDE_OUT];
            cramming_scalar(&input, &mut expected, n);

            for level in simd::LEVEL_SSE2..=max_level {
                assert_eq!(simd::select(level), level);
                let mut got = [f64::NAN; 3 * STRIDE_OUT];
                assert!(
                    cramming::compute(&input, &mut got, n),
                    "{label} level {level}: expected SIMD kernel to execute"
                );
                for v in &got {
                    assert!(v.is_finite(), "{label} level {level}: non-finite output {v}");
                }
                for i in 0..n {
                    let o = i * STRIDE_OUT;
                    assert_eq!(got[o], expected[o], "{label} level {level} id[{i}]");
                    assert_eq!(got[o + 3], expected[o + 3], "{label} level {level} crowd[{i}]");
                    for k in 1..3 {
                        let tol = 1e-12 * (1.0 + expected[o + k].abs());
                        assert!(
                            (got[o + k] - expected[o + k]).abs() <= tol,
                            "{label} level {level} out[{i}][{k}] got={} expected={}",
                            got[o + k],
                            expected[o + k]
                        );
                    }
                }
            }
        }
    }

    #[test]
    fn redstone_bfs_sanitizes_nan_and_inf() {

        let request = [
            f64::NAN, 1.0, -1.0, -1.0, -1.0, -1.0, -1.0, -1.0, -1.0,
            0.0, -1.0, -1.0, -1.0, -1.0, -1.0, -1.0, -1.0, -1.0,
            15.0, 0.0, 3.0, -1.0, -1.0, -1.0, -1.0, -1.0, -1.0,
            f64::NEG_INFINITY, -1.0, -1.0, -1.0, -1.0, -1.0, -1.0, -1.0, -1.0,
            f64::NAN, -1.0, -1.0, -1.0, -1.0, -1.0, -1.0, -1.0, -1.0,
        ];
        let mut output = [-1.0f64; 5];
        unsafe {
            nephritis_compute_redstone_bfs(request.as_ptr(), output.as_mut_ptr(), 5);
        }
        assert_eq!(output, [14.0, 13.0, 15.0, 14.0, 0.0]);
    }

    #[test]
    fn cramming_ffi_handles_max_half_overflow_without_panic() {
        let _guard = simd::test_lock();
        simd::select(simd::detect());
        let input = [
            1.0, FLAG_PUSHABLE as f64, 0.0, 0.0, f64::MAX * 0.75, 0.0, 1.0, 1.0,
            2.0, FLAG_PUSHABLE as f64, 0.2, 0.0, 0.5, 0.0, 1.0, 2.0,
        ];
        let mut output = [f64::NAN; 2 * STRIDE_OUT];
        unsafe {
            nephritis_compute_cramming(input.as_ptr(), output.as_mut_ptr(), 2);
        }
        assert!(output.iter().all(|v| v.is_finite()), "non-finite output on 2*max_half=+Inf fallback: {output:?}");
        assert_eq!(output[3], 1.0);
        assert_eq!(output[STRIDE_OUT + 3], 1.0);
    }

    #[test]
    fn aabb_filter_ffi_validates_query_stride_capacity_and_nulls() {
        let _guard = simd::test_lock();
        let max_level = simd::detect();
        let stride = 8usize;
        let count = 4usize;
        let mut planes = vec![0.0f64; 6 * stride];
        for i in 0..count {
            planes[i] = i as f64;
            planes[3 * stride + i] = i as f64 + 1.0;
            planes[stride + i] = 0.0;
            planes[4 * stride + i] = 1.0;
            planes[2 * stride + i] = 0.0;
            planes[5 * stride + i] = 1.0;
        }
        let mut hits = [-99i32; 8];
        let valid_q = [0.5, 0.0, 0.0, 2.5, 1.0, 1.0, stride as f64, 8.0];

        unsafe {
            assert_eq!(nephritis_aabb_filter(std::ptr::null(), valid_q.as_ptr(), hits.as_mut_ptr(), 1), -1);
            assert_eq!(nephritis_aabb_filter(planes.as_ptr(), std::ptr::null(), hits.as_mut_ptr(), 1), -1);
            assert_eq!(nephritis_aabb_filter(planes.as_ptr(), valid_q.as_ptr(), std::ptr::null_mut(), 1), -1);
            assert_eq!(nephritis_aabb_filter(planes.as_ptr(), valid_q.as_ptr(), hits.as_mut_ptr(), -1), -1);
            assert_eq!(nephritis_aabb_filter(planes.as_ptr(), valid_q.as_ptr(), hits.as_mut_ptr(), stride as i32 + 1), -1);

            let bad_values = [f64::NAN, f64::INFINITY, f64::NEG_INFINITY, -1.0, (i32::MAX as f64) + 1.0];
            for bad in bad_values {
                let bad_stride = [0.5, 0.0, 0.0, 2.5, 1.0, 1.0, bad, 8.0];
                assert_eq!(nephritis_aabb_filter(planes.as_ptr(), bad_stride.as_ptr(), hits.as_mut_ptr(), 4), -1);
                let bad_cap = [0.5, 0.0, 0.0, 2.5, 1.0, 1.0, stride as f64, bad];
                assert_eq!(nephritis_aabb_filter(planes.as_ptr(), bad_cap.as_ptr(), hits.as_mut_ptr(), 4), -1);
            }

            for level in simd::LEVEL_SCALAR..=max_level {
                simd::select(level);
                hits.fill(-99);
                let got = nephritis_aabb_filter(planes.as_ptr(), valid_q.as_ptr(), hits.as_mut_ptr(), count as i32);
                assert_eq!(got, 3, "level {level}");
                assert_eq!(&hits[..3], &[0, 1, 2], "level {level}");
                assert!(hits[3..].iter().all(|&h| h == -99), "level {level} sentinel modified");

                let cap_small = [0.5, 0.0, 0.0, 2.5, 1.0, 1.0, stride as f64, 2.0];
                hits.fill(-99);
                assert_eq!(nephritis_aabb_filter(planes.as_ptr(), cap_small.as_ptr(), hits.as_mut_ptr(), count as i32), -1);
                assert!(hits[2..].iter().all(|&h| h == -99), "level {level} wrote past cap=2");
            }
        }
    }
}
