#![cfg_attr(not(target_arch = "x86_64"), allow(dead_code, unused_imports))]

#[cfg(target_arch = "x86_64")]
use crate::simd::{self, Simd};
use crate::{FLAG_NO_PHYSICS, FLAG_PASSENGER, FLAG_PUSHABLE, FLAG_VEHICLE};
use crate::{MIN_CELL_SIZE, MIN_CONTACT, PUSH_SCALE, STRIDE_IN, STRIDE_OUT};

const MIN_TABLE_SIZE: usize = 8192;

const PAD: usize = 8;

#[derive(Clone, Copy)]
struct Cell {
    cx: i32,
    cz: i32,
    start: usize,
    end: usize,
}

struct Data {
    live: usize,
    x: Vec<f64>,
    z: Vec<f64>,
    half: Vec<f64>,
    min_y: Vec<f64>,
    max_y: Vec<f64>,
    root: Vec<f64>,

    push: Vec<f64>,

    crowd: Vec<f64>,
    acc_x: Vec<f64>,
    acc_z: Vec<f64>,
    acc_c: Vec<f64>,
    orig: Vec<u32>,
    cells: Vec<Cell>,
    table: Vec<i32>,
    table_mask: usize,
}

#[inline]
fn hash_cell(cx: i32, cz: i32, mask: usize) -> usize {
    let mut x = ((cz as u32 as u64) << 32) | cx as u32 as u64;
    x ^= x >> 33;
    x = x.wrapping_mul(0xff51afd7ed558ccd);
    x ^= x >> 33;
    x = x.wrapping_mul(0xc4ceb9fe1a85ec53);
    x ^= x >> 33;
    x as usize & mask
}

#[inline]
fn cell_coord(value: f64, size: f64) -> i32 {
    (value / size).floor() as i32
}

impl Data {

    fn build(input: &[f64], n: usize) -> Option<Data> {
        let mut live_ids: Vec<u32> = Vec::with_capacity(n);
        let mut max_half = 0.0f64;
        for i in 0..n {
            let b = i * STRIDE_IN;
            let flags_f = input[b + 1];
            if !flags_f.is_finite() || ((flags_f as u32) & FLAG_NO_PHYSICS) != 0 {
                continue;
            }
            let (x, z, half) = (input[b + 2], input[b + 3], input[b + 4]);
            let (min_y, max_y, root) = (input[b + 5], input[b + 6], input[b + 7]);
            if !(x.is_finite()
                && z.is_finite()
                && half.is_finite()
                && min_y.is_finite()
                && max_y.is_finite()
                && root.is_finite())
            {
                return None;
            }
            if half < 0.0 || min_y > max_y {
                continue;
            }
            max_half = max_half.max(half);
            live_ids.push(i as u32);
        }
        let live = live_ids.len();
        let cell_size = (2.0 * max_half).max(MIN_CELL_SIZE);
        if !cell_size.is_finite() {
            return None;
        }

        let table_size = live.saturating_mul(4).next_power_of_two().max(MIN_TABLE_SIZE);
        let table_mask = table_size - 1;
        let mut cells: Vec<Cell> = Vec::new();
        let mut table = vec![-1i32; table_size];
        let mut cell_of = vec![0u32; live];
        for (k, &id) in live_ids.iter().enumerate() {
            let b = id as usize * STRIDE_IN;
            let cx = cell_coord(input[b + 2], cell_size);
            let cz = cell_coord(input[b + 3], cell_size);
            let mut slot = hash_cell(cx, cz, table_mask);
            let mut found = None;
            for _ in 0..table_size {
                let entry = table[slot];
                if entry < 0 {
                    break;
                }
                let c = cells[entry as usize];
                if c.cx == cx && c.cz == cz {
                    found = Some(entry as usize);
                    break;
                }
                slot = (slot + 1) & table_mask;
            }
            let index = match found {
                Some(index) => index,
                None => {
                    if table[slot] >= 0 {
                        return None;
                    }
                    cells.push(Cell { cx, cz, start: 0, end: 0 });
                    table[slot] = (cells.len() - 1) as i32;
                    cells.len() - 1
                }
            };
            cells[index].end += 1;
            cell_of[k] = index as u32;
        }

        let mut offset = 0usize;
        for cell in cells.iter_mut() {
            let count = cell.end;
            cell.start = offset;
            cell.end = offset;
            offset += count;
        }

        let len = live + PAD;
        let mut data = Data {
            live,
            x: vec![0.0; len],
            z: vec![0.0; len],
            half: vec![0.0; len],
            min_y: vec![0.0; len],
            max_y: vec![0.0; len],
            root: vec![0.0; len],
            push: vec![0.0; len],
            crowd: vec![0.0; len],
            acc_x: vec![0.0; len],
            acc_z: vec![0.0; len],
            acc_c: vec![0.0; len],
            orig: vec![0u32; len],
            cells,
            table,
            table_mask,
        };
        for (k, &id) in live_ids.iter().enumerate() {
            let b = id as usize * STRIDE_IN;
            let cell = &mut data.cells[cell_of[k] as usize];
            let pos = cell.end;
            cell.end += 1;
            let flags = input[b + 1] as u32;
            let pushable = flags & FLAG_PUSHABLE != 0;
            data.x[pos] = input[b + 2];
            data.z[pos] = input[b + 3];
            data.half[pos] = input[b + 4];
            data.min_y[pos] = input[b + 5];
            data.max_y[pos] = input[b + 6];
            data.root[pos] = (input[b + 7] as i64) as f64;
            data.push[pos] = if pushable && flags & FLAG_VEHICLE == 0 { 1.0 } else { 0.0 };
            data.crowd[pos] = if pushable && flags & FLAG_PASSENGER == 0 { 1.0 } else { 0.0 };
            data.orig[pos] = id;
        }
        Some(data)
    }

    fn find(&self, cx: i32, cz: i32) -> Option<Cell> {
        let len = self.table.len();
        let mut slot = hash_cell(cx, cz, self.table_mask);
        for _ in 0..len {
            let entry = self.table[slot];
            if entry < 0 {
                return None;
            }
            let c = self.cells[entry as usize];
            if c.cx == cx && c.cz == cz {
                return Some(c);
            }
            slot = (slot + 1) & self.table_mask;
        }
        None
    }

    fn write_back(&self, output: &mut [f64]) {
        for pos in 0..self.live {
            let o = self.orig[pos] as usize * STRIDE_OUT;
            output[o + 1] = self.acc_x[pos];
            output[o + 2] = self.acc_z[pos];
            output[o + 3] = self.acc_c[pos];
        }
    }
}

pub fn compute(input: &[f64], output: &mut [f64], n: usize) -> bool {
    #[cfg(target_arch = "x86_64")]
    {
        let level = simd::active();
        if level < simd::LEVEL_SSE2 {
            return false;
        }
        let Some(mut data) = Data::build(input, n) else {
            return false;
        };
        for i in 0..n {
            let id = input[i * STRIDE_IN];
            output[i * STRIDE_OUT] = if id.is_finite() { id } else { 0.0 };
            output[i * STRIDE_OUT + 1] = 0.0;
            output[i * STRIDE_OUT + 2] = 0.0;
            output[i * STRIDE_OUT + 3] = 0.0;
        }
        unsafe {
            match level {
                simd::LEVEL_AVX512 => run_avx512(&mut data),
                simd::LEVEL_AVX2 => run_avx2(&mut data),
                _ => run_sse2(&mut data),
            }
        }
        data.write_back(output);
        true
    }
    #[cfg(not(target_arch = "x86_64"))]
    {
        let _ = (input, output, n);
        false
    }
}

#[cfg(target_arch = "x86_64")]
#[target_feature(enable = "avx512f")]
unsafe fn run_avx512(data: &mut Data) {
    run::<simd::Avx512>(data)
}

#[cfg(target_arch = "x86_64")]
#[target_feature(enable = "avx2")]
unsafe fn run_avx2(data: &mut Data) {
    run::<simd::Avx2>(data)
}

#[cfg(target_arch = "x86_64")]
unsafe fn run_sse2(data: &mut Data) {
    run::<simd::Sse2>(data)
}

#[cfg(target_arch = "x86_64")]
struct Planes {
    x: *mut f64,
    z: *mut f64,
    half: *mut f64,
    min_y: *mut f64,
    max_y: *mut f64,
    root: *mut f64,
    push: *mut f64,
    crowd: *mut f64,
    acc_x: *mut f64,
    acc_z: *mut f64,
    acc_c: *mut f64,
}

#[cfg(target_arch = "x86_64")]
struct Source<S: Simd> {
    x: S::V,
    z: S::V,
    half: S::V,
    min_y: S::V,
    max_y: S::V,
    root: S::V,
    crowd: S::V,
    sum_x: S::V,
    sum_z: S::V,
    sum_c: S::V,
}

#[cfg(target_arch = "x86_64")]
#[inline(always)]
unsafe fn run<S: Simd>(data: &mut Data) {
    let p = Planes {
        x: data.x.as_mut_ptr(),
        z: data.z.as_mut_ptr(),
        half: data.half.as_mut_ptr(),
        min_y: data.min_y.as_mut_ptr(),
        max_y: data.max_y.as_mut_ptr(),
        root: data.root.as_mut_ptr(),
        push: data.push.as_mut_ptr(),
        crowd: data.crowd.as_mut_ptr(),
        acc_x: data.acc_x.as_mut_ptr(),
        acc_z: data.acc_z.as_mut_ptr(),
        acc_c: data.acc_c.as_mut_ptr(),
    };
    const FORWARD: [(i32, i32); 4] = [(1, -1), (1, 0), (1, 1), (0, 1)];

    for ci in 0..data.cells.len() {
        let cell = data.cells[ci];
        let mut forward = [(0usize, 0usize); 4];
        let mut forward_count = 0;
        for (ox, oz) in FORWARD {
            if let Some(other) = data.find(cell.cx.wrapping_add(ox), cell.cz.wrapping_add(oz)) {
                forward[forward_count] = (other.start, other.end);
                forward_count += 1;
            }
        }

        for i in cell.start..cell.end {
            let mut a = Source::<S> {
                x: S::splat(*p.x.add(i)),
                z: S::splat(*p.z.add(i)),
                half: S::splat(*p.half.add(i)),
                min_y: S::splat(*p.min_y.add(i)),
                max_y: S::splat(*p.max_y.add(i)),
                root: S::splat(*p.root.add(i)),
                crowd: S::splat(*p.crowd.add(i)),
                sum_x: S::splat(0.0),
                sum_z: S::splat(0.0),
                sum_c: S::splat(0.0),
            };

            let mut base = i + 1;
            while base < cell.end {
                block::<S>(&p, &mut a, base, cell.end - base);
                base += S::LANES;
            }
            for &(start, end) in &forward[..forward_count] {
                let mut base = start;
                while base < end {
                    block::<S>(&p, &mut a, base, end - base);
                    base += S::LANES;
                }
            }

            *p.acc_x.add(i) -= S::hsum(a.sum_x) * *p.push.add(i);
            *p.acc_z.add(i) -= S::hsum(a.sum_z) * *p.push.add(i);
            *p.acc_c.add(i) += S::hsum(a.sum_c);
        }
    }
}

#[cfg(target_arch = "x86_64")]
#[inline(always)]
unsafe fn block<S: Simd>(p: &Planes, a: &mut Source<S>, base: usize, remaining: usize) {
    let xj = S::load(p.x.add(base));
    let zj = S::load(p.z.add(base));
    let dx = S::sub(xj, a.x);
    let dz = S::sub(zj, a.z);
    let half_sum = S::add(S::load(p.half.add(base)), a.half);

    let mut hit = S::and(
        S::lt(S::abs(dx), half_sum),
        S::lt(S::abs(dz), half_sum),
    );
    hit = S::and(hit, S::lt(a.min_y, S::load(p.max_y.add(base))));
    hit = S::and(hit, S::lt(S::load(p.min_y.add(base)), a.max_y));
    hit = S::and(hit, S::ne(S::load(p.root.add(base)), a.root));
    if remaining < S::LANES {
        hit = S::and(hit, S::head(remaining));
    }
    if S::bits(hit) == 0 {
        return;
    }

    a.sum_c = S::add(a.sum_c, S::select(hit, S::load(p.crowd.add(base))));
    S::store(
        p.acc_c.add(base),
        S::add(S::load(p.acc_c.add(base)), S::select(hit, a.crowd)),
    );

    let f = S::max(S::abs(dx), S::abs(dz));
    let pushed = S::and(hit, S::ge(f, S::splat(MIN_CONTACT)));
    if S::bits(pushed) == 0 {
        return;
    }
    let sqrt_f = S::sqrt(f);
    let one = S::splat(1.0);
    let g = S::min(one, S::div(one, sqrt_f));
    let scale = S::splat(PUSH_SCALE);
    let push_x = S::select(pushed, S::mul(S::mul(S::div(dx, sqrt_f), g), scale));
    let push_z = S::select(pushed, S::mul(S::mul(S::div(dz, sqrt_f), g), scale));

    a.sum_x = S::add(a.sum_x, push_x);
    a.sum_z = S::add(a.sum_z, push_z);
    let receives = S::load(p.push.add(base));
    S::store(
        p.acc_x.add(base),
        S::add(S::load(p.acc_x.add(base)), S::mul(push_x, receives)),
    );
    S::store(
        p.acc_z.add(base),
        S::add(S::load(p.acc_z.add(base)), S::mul(push_z, receives)),
    );
}

#[cfg(all(test, target_arch = "x86_64"))]
mod tests {
    use super::*;
    use crate::cramming_scalar;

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

    fn scenario(rng: &mut Rng, n: usize, extent: f64, widths: &[f64], nophys_every: u64) -> Vec<f64> {
        let mut input = vec![0.0; n * STRIDE_IN];
        let mut passengers_of: Vec<i64> = Vec::new();
        for i in 0..n {
            let b = i * STRIDE_IN;
            let mut flags = 0u32;
            if rng.next() % 5 != 0 {
                flags |= FLAG_PUSHABLE;
            }
            if rng.next() % 9 == 0 {
                flags |= FLAG_VEHICLE;
            }
            let id = i as i64 + 1000;
            let mut root = id;
            if rng.next() % 7 == 0 {
                flags |= FLAG_PASSENGER;
                if !passengers_of.is_empty() {
                    root = passengers_of[(rng.next() % passengers_of.len() as u64) as usize];
                }
            }
            if rng.next() % 11 == 0 {
                passengers_of.push(id);
            }
            if nophys_every > 0 && rng.next() % nophys_every == 0 {
                flags |= FLAG_NO_PHYSICS;
            }
            let width = widths[(rng.next() % widths.len() as u64) as usize];
            let y = (rng.unit() * 3.0).floor();
            input[b] = id as f64;
            input[b + 1] = flags as f64;

            input[b + 2] = ((rng.unit() * extent) * 16.0).floor() / 16.0;
            input[b + 3] = ((rng.unit() * extent) * 16.0).floor() / 16.0;
            input[b + 4] = width * 0.5;
            input[b + 5] = y;
            input[b + 6] = y + 0.5 + rng.unit() * 1.5;
            input[b + 7] = root as f64;
        }
        input
    }

    fn compare(input: &[f64], n: usize, label: &str) {
        let mut expected = vec![0.0; n * STRIDE_OUT];
        cramming_scalar(input, &mut expected, n);
        let original = simd::active();
        for level in simd::LEVEL_SSE2..=simd::detect() {
            simd::select(level);
            let mut got = vec![f64::NAN; n * STRIDE_OUT];
            assert!(compute(input, &mut got, n), "{label}: SIMD kernel refused level {level}");
            for i in 0..n {
                let o = i * STRIDE_OUT;
                assert_eq!(got[o], expected[o], "{label} level {level} id {i}");
                assert_eq!(got[o + 3], expected[o + 3], "{label} level {level} crowd {i}");
                for k in 1..3 {
                    let (g, e) = (got[o + k], expected[o + k]);
                    let tolerance = 1e-9 * (1.0 + e.abs());
                    assert!(
                        (g - e).abs() <= tolerance,
                        "{label} level {level} entity {i} component {k}: simd {g} scalar {e}"
                    );
                }
            }
        }
        simd::select(original);
    }

    #[test]
    fn matches_scalar_kernel_on_random_scenarios() {
        let _guard = simd::test_lock();
        let mut rng = Rng(0xD1B54A32D192ED03);
        let sizes = [1usize, 2, 3, 7, 8, 9, 15, 16, 17, 31, 64, 100, 255, 513, 1000, 2048];
        let layouts: [(f64, &[f64], u64); 5] = [
            (2.0, &[0.6, 0.25, 1.0], 0),
            (6.0, &[0.6, 0.98, 1.4], 13),
            (40.0, &[0.6, 0.98, 2.5], 0),
            (400.0, &[0.6], 17),
            (1.0, &[0.6, 0.6, 0.6], 0),
        ];
        for &n in &sizes {
            for (extent, widths, nophys) in layouts {
                let input = scenario(&mut rng, n, extent, widths, nophys);
                compare(&input, n, &format!("n={n} extent={extent}"));
            }
        }
    }

    #[test]
    fn large_cell_size_and_negative_coordinates() {
        let _guard = simd::test_lock();
        let mut rng = Rng(0x2545F4914F6CDD1D);
        let mut input = scenario(&mut rng, 300, 30.0, &[0.6, 7.5], 0);
        for i in 0..300 {
            input[i * STRIDE_IN + 2] -= 15.0;
            input[i * STRIDE_IN + 3] -= 15.0;
        }
        compare(&input, 300, "negative coordinates / wide entities");
    }

    #[test]
    fn non_finite_input_uses_scalar_fallback() {
        let _guard = simd::test_lock();
        simd::select(simd::detect());
        let mut rng = Rng(7);
        let mut input = scenario(&mut rng, 40, 4.0, &[0.6], 0);
        input[5 * STRIDE_IN + 2] = f64::NAN;
        let mut out = vec![0.0; 40 * STRIDE_OUT];
        assert!(!compute(&input, &mut out, 40));
        assert!(out.iter().all(|&v| v == 0.0), "output must be untouched on refusal");
    }

    #[test]
    fn large_batches_exceeding_legacy_2048_cap_match_scalar() {
        let _guard = simd::test_lock();
        let mut rng = Rng(99);
        let dense = scenario(&mut rng, 4096, 1.5, &[0.6], 0);
        compare(&dense, 4096, "dense 4096");
        let spread = scenario(&mut rng, 10_000, 400.0, &[0.6, 1.2], 19);
        compare(&spread, 10_000, "spread 10000 dynamic table");
    }

    #[test]
    fn max_half_triggers_scalar_fallback_cleanly() {
        let _guard = simd::test_lock();
        simd::select(simd::detect());
        let inf_cell = [
            1.0, FLAG_PUSHABLE as f64, 0.0, 0.0, f64::MAX * 0.75, 0.0, 1.0, 1.0,
            2.0, FLAG_PUSHABLE as f64, 0.2, 0.0, 0.5, 0.0, 1.0, 2.0,
        ];
        let mut out = [-1.0; 2 * STRIDE_OUT];
        assert!(!compute(&inf_cell, &mut out, 2), "2.0 * max_half == +Inf must fall back to scalar");
        assert!(out.iter().all(|&v| v == -1.0), "output untouched on SIMD fallback");

        let half_max = [
            1.0, FLAG_PUSHABLE as f64, 0.0, 0.0, f64::MAX / 2.0, 0.0, 1.0, 1.0,
            2.0, FLAG_PUSHABLE as f64, 0.2, 0.0, 0.5, 0.0, 1.0, 2.0,
        ];
        compare(&half_max, 2, "half = f64::MAX / 2.0");
    }

    #[test]
    fn vehicle_and_passenger_flags_match_scalar() {
        let _guard = simd::test_lock();

        let input = [
            100.0, FLAG_PUSHABLE as f64, 0.0, 0.0, 0.5, 0.0, 1.0, 100.0,
            101.0, (FLAG_PUSHABLE | FLAG_VEHICLE) as f64, 0.1, 0.0, 0.5, 0.0, 1.0, 101.0,
            102.0, (FLAG_PUSHABLE | FLAG_PASSENGER) as f64, 0.2, 0.0, 0.5, 0.0, 1.0, 102.0,
            103.0, (FLAG_PUSHABLE | FLAG_PASSENGER) as f64, 0.3, 0.0, 0.5, 0.0, 1.0, 101.0,
        ];
        compare(&input, 4, "vehicle_and_passenger");

        let mut expected = [0.0; 4 * STRIDE_OUT];
        cramming_scalar(&input, &mut expected, 4);

        assert_eq!(expected[3], 1.0);

        assert_eq!(expected[STRIDE_OUT + 1], 0.0);
        assert_eq!(expected[STRIDE_OUT + 2], 0.0);
        assert_eq!(expected[STRIDE_OUT + 3], 1.0);

        assert!(expected[2 * STRIDE_OUT + 1] != 0.0);
        assert_eq!(expected[2 * STRIDE_OUT + 3], 2.0);

        assert_eq!(expected[3 * STRIDE_OUT + 3], 1.0);
    }
}
