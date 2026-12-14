#![cfg_attr(not(target_arch = "x86_64"), allow(dead_code, unused_imports))]

use crate::simd::{self, Simd};

pub unsafe fn filter(
    planes: *const f64,
    stride: usize,
    count: usize,
    query: &[f64; 6],
    hits: *mut i32,
    cap: usize,
) -> i32 {
    #[cfg(target_arch = "x86_64")]
    {
        match simd::active() {
            simd::LEVEL_AVX512 => return filter_avx512(planes, stride, count, query, hits, cap),
            simd::LEVEL_AVX2 => return filter_avx2(planes, stride, count, query, hits, cap),
            simd::LEVEL_SSE2 => return filter_sse2(planes, stride, count, query, hits, cap),
            _ => {}
        }
    }
    filter_scalar(planes, stride, count, query, hits, cap)
}

#[cfg(target_arch = "x86_64")]
#[target_feature(enable = "avx512f")]
unsafe fn filter_avx512(
    planes: *const f64,
    stride: usize,
    count: usize,
    query: &[f64; 6],
    hits: *mut i32,
    cap: usize,
) -> i32 {
    filter_kernel::<simd::Avx512>(planes, stride, count, query, hits, cap)
}

#[cfg(target_arch = "x86_64")]
#[target_feature(enable = "avx2")]
unsafe fn filter_avx2(
    planes: *const f64,
    stride: usize,
    count: usize,
    query: &[f64; 6],
    hits: *mut i32,
    cap: usize,
) -> i32 {
    filter_kernel::<simd::Avx2>(planes, stride, count, query, hits, cap)
}

#[cfg(target_arch = "x86_64")]
unsafe fn filter_sse2(
    planes: *const f64,
    stride: usize,
    count: usize,
    query: &[f64; 6],
    hits: *mut i32,
    cap: usize,
) -> i32 {
    filter_kernel::<simd::Sse2>(planes, stride, count, query, hits, cap)
}

#[cfg(target_arch = "x86_64")]
#[inline(always)]
unsafe fn filter_kernel<S: Simd>(
    planes: *const f64,
    stride: usize,
    count: usize,
    query: &[f64; 6],
    hits: *mut i32,
    cap: usize,
) -> i32 {
    let min_x = planes;
    let min_y = planes.add(stride);
    let min_z = planes.add(2 * stride);
    let max_x = planes.add(3 * stride);
    let max_y = planes.add(4 * stride);
    let max_z = planes.add(5 * stride);

    let q_min_x = S::splat(query[0]);
    let q_min_y = S::splat(query[1]);
    let q_min_z = S::splat(query[2]);
    let q_max_x = S::splat(query[3]);
    let q_max_y = S::splat(query[4]);
    let q_max_z = S::splat(query[5]);

    let mut written = 0usize;
    let mut base = 0usize;
    while base + S::LANES <= count {
        let x = S::and(
            S::lt(S::load(min_x.add(base)), q_max_x),
            S::lt(q_min_x, S::load(max_x.add(base))),
        );
        let y = S::and(
            S::lt(S::load(min_y.add(base)), q_max_y),
            S::lt(q_min_y, S::load(max_y.add(base))),
        );
        let z = S::and(
            S::lt(S::load(min_z.add(base)), q_max_z),
            S::lt(q_min_z, S::load(max_z.add(base))),
        );
        let mut bits = S::bits(S::and(x, S::and(y, z)));
        if bits != 0 {
            if written + bits.count_ones() as usize > cap {
                return -1;
            }
            while bits != 0 {
                *hits.add(written) = (base + bits.trailing_zeros() as usize) as i32;
                written += 1;
                bits &= bits - 1;
            }
        }
        base += S::LANES;
    }

    match scalar_range(planes, stride, base, count, query, hits, written, cap) {
        Some(total) => total as i32,
        None => -1,
    }
}

unsafe fn filter_scalar(
    planes: *const f64,
    stride: usize,
    count: usize,
    query: &[f64; 6],
    hits: *mut i32,
    cap: usize,
) -> i32 {
    match scalar_range(planes, stride, 0, count, query, hits, 0, cap) {
        Some(total) => total as i32,
        None => -1,
    }
}

#[inline(always)]
unsafe fn scalar_range(
    planes: *const f64,
    stride: usize,
    from: usize,
    count: usize,
    query: &[f64; 6],
    hits: *mut i32,
    mut written: usize,
    cap: usize,
) -> Option<usize> {
    let mut slot = from;
    while slot < count {
        let hit = *planes.add(slot) < query[3]
            && *planes.add(3 * stride + slot) > query[0]
            && *planes.add(stride + slot) < query[4]
            && *planes.add(4 * stride + slot) > query[1]
            && *planes.add(2 * stride + slot) < query[5]
            && *planes.add(5 * stride + slot) > query[2];
        if hit {
            if written >= cap {
                return None;
            }
            *hits.add(written) = slot as i32;
            written += 1;
        }
        slot += 1;
    }
    Some(written)
}

#[cfg(test)]
mod tests {
    use super::*;

    struct Rng(u64);
    impl Rng {
        fn next(&mut self) -> u64 {
            self.0 ^= self.0 << 13;
            self.0 ^= self.0 >> 7;
            self.0 ^= self.0 << 17;
            self.0
        }
        fn unit(&mut self) -> f64 {
            (self.next() >> 11) as f64 / (1u64 << 53) as f64
        }
    }

    fn reference(planes: &[f64], stride: usize, count: usize, q: &[f64; 6]) -> Vec<i32> {
        (0..count)
            .filter(|&i| {
                planes[i] < q[3]
                    && planes[3 * stride + i] > q[0]
                    && planes[stride + i] < q[4]
                    && planes[4 * stride + i] > q[1]
                    && planes[2 * stride + i] < q[5]
                    && planes[5 * stride + i] > q[2]
            })
            .map(|i| i as i32)
            .collect()
    }

    fn levels() -> Vec<i32> {
        (simd::LEVEL_SCALAR..=simd::detect()).collect()
    }

    fn random_boxes(rng: &mut Rng, stride: usize, count: usize, spread: f64) -> Vec<f64> {
        let mut planes = vec![f64::NAN; 6 * stride];
        for i in 0..count {
            let kind = rng.next() % 32;
            if kind == 0 {

                for p in 0..3 {
                    planes[p * stride + i] = f64::INFINITY;
                    planes[(p + 3) * stride + i] = f64::NEG_INFINITY;
                }
                continue;
            }
            if kind == 1 {
                continue;
            }
            for axis in 0..3 {

                let lo = ((rng.unit() * spread) * 4.0).floor() / 4.0;
                let len = ((rng.unit() * 3.0) * 4.0).floor() / 4.0 + 0.25;
                planes[axis * stride + i] = lo;
                planes[(axis + 3) * stride + i] = lo + len;
            }
        }
        planes
    }

    #[test]
    fn matches_reference_for_all_levels_and_tails() {
        let _guard = simd::test_lock();
        let mut rng = Rng(0x9E3779B97F4A7C15);
        let original = simd::active();
        for level in levels() {
            assert_eq!(simd::select(level), level);
            for count in (0..70).chain([127, 128, 129, 500, 1000, 1031]) {
                let stride = count + 3;
                for round in 0..20 {
                    let planes = random_boxes(&mut rng, stride, count, 8.0 + round as f64);
                    let mut q = [0.0; 6];
                    for axis in 0..3 {
                        let lo = ((rng.unit() * 8.0) * 4.0).floor() / 4.0;
                        q[axis] = lo;
                        q[axis + 3] = lo + ((rng.unit() * 4.0) * 4.0).floor() / 4.0;
                    }
                    let expected = reference(&planes, stride, count, &q);
                    let mut hits = vec![-7i32; count + 5];
                    let got = unsafe {
                        filter(planes.as_ptr(), stride, count, &q, hits.as_mut_ptr(), count)
                    };
                    assert_eq!(got as usize, expected.len(), "level {level} count {count}");
                    assert_eq!(&hits[..expected.len()], &expected[..], "level {level} count {count}");

                    assert!(hits[expected.len()..].iter().all(|&h| h == -7), "level {level} overran");
                }
            }
        }
        simd::select(original);
    }

    #[test]
    fn reports_overflow_instead_of_writing_past_capacity() {
        let _guard = simd::test_lock();
        let original = simd::active();
        for level in levels() {
            simd::select(level);
            let count = 40;
            let stride = 40;
            let mut planes = vec![0.0; 6 * stride];
            for i in 0..count {
                planes[i] = 0.0;
                planes[3 * stride + i] = 1.0;
                planes[stride + i] = 0.0;
                planes[4 * stride + i] = 1.0;
                planes[2 * stride + i] = 0.0;
                planes[5 * stride + i] = 1.0;
            }
            let q = [0.25, 0.25, 0.25, 0.75, 0.75, 0.75];
            let mut hits = vec![-1i32; 64];
            let got = unsafe { filter(planes.as_ptr(), stride, count, &q, hits.as_mut_ptr(), 10) };
            assert_eq!(got, -1, "level {level}");
            assert!(hits[10..].iter().all(|&h| h == -1), "level {level} wrote past capacity");
        }
        simd::select(original);
    }

    #[test]
    fn nan_query_never_intersects_across_all_levels() {
        let _guard = simd::test_lock();
        let original = simd::active();
        let count = 36;
        let stride = 36;
        let mut planes = vec![0.0; 6 * stride];
        for i in 0..count {
            planes[3 * stride + i] = 1.0;
            planes[4 * stride + i] = 1.0;
            planes[5 * stride + i] = 1.0;
        }
        let q = [f64::NAN, 0.0, 0.0, 1.0, 1.0, 1.0];
        let mut hits = vec![-5i32; count];
        for level in levels() {
            simd::select(level);
            let got = unsafe { filter(planes.as_ptr(), stride, count, &q, hits.as_mut_ptr(), count) };
            assert_eq!(got, 0, "level {level}");
            assert!(hits.iter().all(|&h| h == -5), "level {level} wrote on NaN query");
        }
        simd::select(original);
    }
}
