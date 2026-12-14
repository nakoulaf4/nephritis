#![cfg_attr(not(target_arch = "x86_64"), allow(dead_code, unused_imports))]

use core::sync::atomic::{AtomicI32, Ordering};

#[cfg_attr(not(test), allow(dead_code))]
pub const LEVEL_SCALAR: i32 = 0;
pub const LEVEL_SSE2: i32 = 1;
pub const LEVEL_AVX2: i32 = 2;
pub const LEVEL_AVX512: i32 = 3;

static ACTIVE: AtomicI32 = AtomicI32::new(-1);

#[cfg(test)]
static TEST_LOCK: std::sync::Mutex<()> = std::sync::Mutex::new(());

#[cfg(test)]
pub(crate) struct TestGuard {
    _guard: std::sync::MutexGuard<'static, ()>,
    original: i32,
}

#[cfg(test)]
impl Drop for TestGuard {
    fn drop(&mut self) {
        select(self.original);
    }
}

#[cfg(test)]
pub(crate) fn test_lock() -> TestGuard {
    let guard = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
    let original = active();
    TestGuard { _guard: guard, original }
}

pub fn detect() -> i32 {
    #[cfg(target_arch = "x86_64")]
    {
        if std::is_x86_feature_detected!("avx512f") {
            return LEVEL_AVX512;
        }
        if std::is_x86_feature_detected!("avx2") {
            return LEVEL_AVX2;
        }

        LEVEL_SSE2
    }
    #[cfg(not(target_arch = "x86_64"))]
    {
        LEVEL_SCALAR
    }
}

pub fn active() -> i32 {
    let value = ACTIVE.load(Ordering::Relaxed);
    if value >= 0 {
        return value;
    }
    let detected = detect();
    ACTIVE.store(detected, Ordering::Relaxed);
    detected
}

pub fn select(requested: i32) -> i32 {
    let best = detect();
    let level = if requested < 0 {
        best
    } else if requested <= best {
        requested
    } else {
        return -1;
    };
    ACTIVE.store(level, Ordering::Relaxed);
    level
}

pub static LANE_INDEX: [f64; 8] = [0.0, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0];

pub trait Simd {
    const LANES: usize;
    type V: Copy;

    type M: Copy;

    unsafe fn splat(x: f64) -> Self::V;
    unsafe fn load(p: *const f64) -> Self::V;
    unsafe fn store(p: *mut f64, v: Self::V);
    unsafe fn add(a: Self::V, b: Self::V) -> Self::V;
    unsafe fn sub(a: Self::V, b: Self::V) -> Self::V;
    unsafe fn mul(a: Self::V, b: Self::V) -> Self::V;
    unsafe fn div(a: Self::V, b: Self::V) -> Self::V;
    unsafe fn min(a: Self::V, b: Self::V) -> Self::V;
    unsafe fn max(a: Self::V, b: Self::V) -> Self::V;
    unsafe fn sqrt(a: Self::V) -> Self::V;
    unsafe fn abs(a: Self::V) -> Self::V;

    unsafe fn lt(a: Self::V, b: Self::V) -> Self::M;

    unsafe fn ge(a: Self::V, b: Self::V) -> Self::M;

    unsafe fn ne(a: Self::V, b: Self::V) -> Self::M;
    unsafe fn and(a: Self::M, b: Self::M) -> Self::M;

    unsafe fn bits(m: Self::M) -> u32;

    unsafe fn select(m: Self::M, v: Self::V) -> Self::V;

    #[inline(always)]
    unsafe fn head(count: usize) -> Self::M {
        Self::lt(Self::load(LANE_INDEX.as_ptr()), Self::splat(count as f64))
    }

    #[inline(always)]
    unsafe fn hsum(v: Self::V) -> f64 {
        let mut tmp = [0.0f64; 8];
        Self::store(tmp.as_mut_ptr(), v);
        let mut sum = 0.0;
        let mut i = 0;
        while i < Self::LANES {
            sum += tmp[i];
            i += 1;
        }
        sum
    }
}

#[cfg(target_arch = "x86_64")]
pub use x86::{Avx2, Avx512, Sse2};

#[cfg(target_arch = "x86_64")]
mod x86 {
    use super::Simd;
    use core::arch::x86_64::*;

    pub struct Sse2;
    pub struct Avx2;
    pub struct Avx512;

    impl Simd for Sse2 {
        const LANES: usize = 2;
        type V = __m128d;
        type M = __m128d;

        #[inline(always)]
        unsafe fn splat(x: f64) -> __m128d { _mm_set1_pd(x) }
        #[inline(always)]
        unsafe fn load(p: *const f64) -> __m128d { _mm_loadu_pd(p) }
        #[inline(always)]
        unsafe fn store(p: *mut f64, v: __m128d) { _mm_storeu_pd(p, v) }
        #[inline(always)]
        unsafe fn add(a: __m128d, b: __m128d) -> __m128d { _mm_add_pd(a, b) }
        #[inline(always)]
        unsafe fn sub(a: __m128d, b: __m128d) -> __m128d { _mm_sub_pd(a, b) }
        #[inline(always)]
        unsafe fn mul(a: __m128d, b: __m128d) -> __m128d { _mm_mul_pd(a, b) }
        #[inline(always)]
        unsafe fn div(a: __m128d, b: __m128d) -> __m128d { _mm_div_pd(a, b) }
        #[inline(always)]
        unsafe fn min(a: __m128d, b: __m128d) -> __m128d { _mm_min_pd(a, b) }
        #[inline(always)]
        unsafe fn max(a: __m128d, b: __m128d) -> __m128d { _mm_max_pd(a, b) }
        #[inline(always)]
        unsafe fn sqrt(a: __m128d) -> __m128d { _mm_sqrt_pd(a) }
        #[inline(always)]
        unsafe fn abs(a: __m128d) -> __m128d { _mm_andnot_pd(_mm_set1_pd(-0.0), a) }
        #[inline(always)]
        unsafe fn lt(a: __m128d, b: __m128d) -> __m128d { _mm_cmplt_pd(a, b) }
        #[inline(always)]
        unsafe fn ge(a: __m128d, b: __m128d) -> __m128d { _mm_cmpge_pd(a, b) }
        #[inline(always)]
        unsafe fn ne(a: __m128d, b: __m128d) -> __m128d { _mm_cmpneq_pd(a, b) }
        #[inline(always)]
        unsafe fn and(a: __m128d, b: __m128d) -> __m128d { _mm_and_pd(a, b) }
        #[inline(always)]
        unsafe fn bits(m: __m128d) -> u32 { _mm_movemask_pd(m) as u32 }
        #[inline(always)]
        unsafe fn select(m: __m128d, v: __m128d) -> __m128d { _mm_and_pd(m, v) }
    }

    impl Simd for Avx2 {
        const LANES: usize = 4;
        type V = __m256d;
        type M = __m256d;

        #[inline(always)]
        unsafe fn splat(x: f64) -> __m256d { _mm256_set1_pd(x) }
        #[inline(always)]
        unsafe fn load(p: *const f64) -> __m256d { _mm256_loadu_pd(p) }
        #[inline(always)]
        unsafe fn store(p: *mut f64, v: __m256d) { _mm256_storeu_pd(p, v) }
        #[inline(always)]
        unsafe fn add(a: __m256d, b: __m256d) -> __m256d { _mm256_add_pd(a, b) }
        #[inline(always)]
        unsafe fn sub(a: __m256d, b: __m256d) -> __m256d { _mm256_sub_pd(a, b) }
        #[inline(always)]
        unsafe fn mul(a: __m256d, b: __m256d) -> __m256d { _mm256_mul_pd(a, b) }
        #[inline(always)]
        unsafe fn div(a: __m256d, b: __m256d) -> __m256d { _mm256_div_pd(a, b) }
        #[inline(always)]
        unsafe fn min(a: __m256d, b: __m256d) -> __m256d { _mm256_min_pd(a, b) }
        #[inline(always)]
        unsafe fn max(a: __m256d, b: __m256d) -> __m256d { _mm256_max_pd(a, b) }
        #[inline(always)]
        unsafe fn sqrt(a: __m256d) -> __m256d { _mm256_sqrt_pd(a) }
        #[inline(always)]
        unsafe fn abs(a: __m256d) -> __m256d { _mm256_andnot_pd(_mm256_set1_pd(-0.0), a) }
        #[inline(always)]
        unsafe fn lt(a: __m256d, b: __m256d) -> __m256d { _mm256_cmp_pd::<_CMP_LT_OQ>(a, b) }
        #[inline(always)]
        unsafe fn ge(a: __m256d, b: __m256d) -> __m256d { _mm256_cmp_pd::<_CMP_GE_OQ>(a, b) }
        #[inline(always)]
        unsafe fn ne(a: __m256d, b: __m256d) -> __m256d { _mm256_cmp_pd::<_CMP_NEQ_UQ>(a, b) }
        #[inline(always)]
        unsafe fn and(a: __m256d, b: __m256d) -> __m256d { _mm256_and_pd(a, b) }
        #[inline(always)]
        unsafe fn bits(m: __m256d) -> u32 { _mm256_movemask_pd(m) as u32 }
        #[inline(always)]
        unsafe fn select(m: __m256d, v: __m256d) -> __m256d { _mm256_and_pd(m, v) }
    }

    impl Simd for Avx512 {
        const LANES: usize = 8;
        type V = __m512d;
        type M = __mmask8;

        #[inline(always)]
        unsafe fn splat(x: f64) -> __m512d { _mm512_set1_pd(x) }
        #[inline(always)]
        unsafe fn load(p: *const f64) -> __m512d { _mm512_loadu_pd(p) }
        #[inline(always)]
        unsafe fn store(p: *mut f64, v: __m512d) { _mm512_storeu_pd(p, v) }
        #[inline(always)]
        unsafe fn add(a: __m512d, b: __m512d) -> __m512d { _mm512_add_pd(a, b) }
        #[inline(always)]
        unsafe fn sub(a: __m512d, b: __m512d) -> __m512d { _mm512_sub_pd(a, b) }
        #[inline(always)]
        unsafe fn mul(a: __m512d, b: __m512d) -> __m512d { _mm512_mul_pd(a, b) }
        #[inline(always)]
        unsafe fn div(a: __m512d, b: __m512d) -> __m512d { _mm512_div_pd(a, b) }
        #[inline(always)]
        unsafe fn min(a: __m512d, b: __m512d) -> __m512d { _mm512_min_pd(a, b) }
        #[inline(always)]
        unsafe fn max(a: __m512d, b: __m512d) -> __m512d { _mm512_max_pd(a, b) }
        #[inline(always)]
        unsafe fn sqrt(a: __m512d) -> __m512d { _mm512_sqrt_pd(a) }
        #[inline(always)]
        unsafe fn abs(a: __m512d) -> __m512d { _mm512_abs_pd(a) }
        #[inline(always)]
        unsafe fn lt(a: __m512d, b: __m512d) -> __mmask8 { _mm512_cmp_pd_mask::<_CMP_LT_OQ>(a, b) }
        #[inline(always)]
        unsafe fn ge(a: __m512d, b: __m512d) -> __mmask8 { _mm512_cmp_pd_mask::<_CMP_GE_OQ>(a, b) }
        #[inline(always)]
        unsafe fn ne(a: __m512d, b: __m512d) -> __mmask8 { _mm512_cmp_pd_mask::<_CMP_NEQ_UQ>(a, b) }
        #[inline(always)]
        unsafe fn and(a: __mmask8, b: __mmask8) -> __mmask8 { a & b }
        #[inline(always)]
        unsafe fn bits(m: __mmask8) -> u32 { m as u32 }
        #[inline(always)]
        unsafe fn select(m: __mmask8, v: __m512d) -> __m512d { _mm512_maskz_mov_pd(m, v) }
    }
}
