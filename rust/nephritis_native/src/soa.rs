#![cfg_attr(not(target_arch = "x86_64"), allow(dead_code, unused_imports))]

use std::cell::RefCell;

#[cfg(target_arch = "x86_64")]
use crate::simd::{self, Simd};
use crate::{MAX_ENTITIES, MIN_CONTACT, PUSH_SCALE};

pub const GRID_MAGIC: u32 = 0x4E50_534F;

// Compact 80-byte HotEntity input record (1 sequential stream from Java -> zero L1 set thrashing)
// Offsets (all naturally aligned):
//  0..8:  x: f64
//  8..16: y: f64
// 16..24: z: f64
// 24..32: half_w: f64
// 32..40: box_min_y: f64
// 40..48: box_max_y: f64
// 48..52: min_x: f32
// 52..56: max_x: f32
// 56..60: min_z: f32
// 60..64: max_z: f32
// 64..68: flags: u32
// 68..72: type_mask: u32
// 72..76: root_id: i32
// 76..80: reserved: u32
pub const HOT_RECORD_BYTES: usize = 80;

// Hot flags bits (must match EntitySoALayout.java)
pub const FLAG_ALIVE: u32 = 1 << 0;
pub const FLAG_PUSHABLE: u32 = 1 << 1;
#[allow(dead_code)]
pub const FLAG_COLLIDABLE: u32 = 1 << 2;
pub const FLAG_ON_GROUND: u32 = 1 << 3;
pub const FLAG_NO_PHYSICS: u32 = 1 << 4;
pub const FLAG_VEHICLE: u32 = 1 << 5;
pub const FLAG_PASSENGER: u32 = 1 << 6;
pub const FLAG_IN_FLUID: u32 = 1 << 7;
pub const FLAG_HAS_TARGET: u32 = 1 << 8;
pub const FLAG_IS_MOB: u32 = 1 << 9;
pub const TIER_SHIFT: u32 = 10;
pub const TIER_MASK: u32 = 3 << TIER_SHIFT;
#[allow(dead_code)]
pub const TIER_0: u32 = 0;
#[allow(dead_code)]
pub const TIER_1: u32 = 1;
pub const TIER_2: u32 = 2;
pub const FLAG_WAKE_LOCK: u32 = 1 << 12;
pub const FLAG_MOVING: u32 = 1 << 13;

// Cold dirtyFlags bits (must match EntitySoALayout.java)
pub const DIRTY_PUSH: u8 = 1 << 0;
pub const DIRTY_CRAM: u8 = 1 << 1;
pub const DIRTY_NEAREST_PLAYER: u8 = 1 << 2;
pub const DIRTY_IDLE_SLEEP: u8 = 1 << 3;
pub const DIRTY_FALLBACK_PUSH: u8 = 1 << 4;

// Batch control flags
pub const BATCH_DO_CRAM: u32 = 1 << 0;
pub const BATCH_DO_NEAREST: u32 = 1 << 1;
pub const BATCH_DO_SLEEP: u32 = 1 << 2;
pub const BATCH_SLEEP_NO_PLAYERS: u32 = 1 << 3;

const VANILLA_PAIR_FACTOR: f64 = 2.0;
const CRAM_PAD: usize = 8;
const GRID_HEADER_BYTES: usize = 64;
const LINEAR_SCAN_CELL_LIMIT: i64 = 196;

#[repr(C)]
#[derive(Clone, Copy)]
struct HotRecord {
    x: f64,
    y: f64,
    z: f64,
    half_w: f64,
    box_min_y: f64,
    box_max_y: f64,
    min_x: f32,
    max_x: f32,
    min_z: f32,
    max_z: f32,
    flags: u32,
    type_mask: u32,
    root_id: i32,
    _pad: u32,
}

#[inline]
pub const fn hot_bytes(stride: usize) -> usize {
    ((stride * HOT_RECORD_BYTES) + 63) & !63
}

#[inline]
pub const fn cold_bytes(stride: usize) -> usize {
    ((stride * (7 * 4 + 1)) + 63) & !63
}

#[inline]
pub const fn players_bytes(max_players: usize) -> usize {
    ((max_players * 3 * 8) + 63) & !63
}

#[inline]
pub const fn grid_bytes(stride: usize, table_size: usize) -> usize {
    GRID_HEADER_BYTES + stride * (9 * 4 + 4 * 4) + table_size * 4
}

#[inline]
fn spread_bits_32(v: u32) -> u64 {
    let mut x = v as u64;
    x = (x | (x << 16)) & 0x0000_FFFF_0000_FFFF;
    x = (x | (x << 8)) & 0x00FF_00FF_00FF_00FF;
    x = (x | (x << 4)) & 0x0F0F_0F0F_0F0F_0F0F;
    x = (x | (x << 2)) & 0x3333_3333_3333_3333;
    x = (x | (x << 1)) & 0x5555_5555_5555_5555;
    x
}

#[inline]
pub fn morton2d(cx: i32, cz: i32) -> u64 {
    let ux = (cx as u32).wrapping_add(0x8000_0000);
    let uz = (cz as u32).wrapping_add(0x8000_0000);
    spread_bits_32(ux) | (spread_bits_32(uz) << 1)
}

#[inline]
fn hash_cell(cx: i32, cz: i32, mask: usize) -> usize {
    let mut x = ((cz as u32 as u64) << 32) | (cx as u32 as u64);
    x ^= x >> 33;
    x = x.wrapping_mul(0xff51afd7ed558ccd);
    x ^= x >> 33;
    x = x.wrapping_mul(0xc4ceb9fe1a85ec53);
    x ^= x >> 33;
    (x as usize) & mask
}

#[inline]
fn cell_coord_f64(v: f64, inv_cell: f64) -> i32 {
    (v * inv_cell).floor() as i32
}

#[inline]
fn cell_coord_f32(v: f32, inv_cell: f32) -> i32 {
    (v * inv_cell).floor() as i32
}

#[derive(Clone, Copy)]
struct BuildCell {
    cx: i32,
    cz: i32,
    morton: u64,
    count: u32,
    cram_t01: u32,
    cram_t2: u32,
    orig_idx: u32,
    slot: u32,
}

#[derive(Clone, Copy)]
struct CramCell {
    cx: i32,
    cz: i32,
    start: usize,
    t2_start: usize,
    end: usize,
}

struct SoaScratch {
    build_cells: Vec<BuildCell>,
    cell_of: Vec<u32>,
    cell_remap: Vec<u32>,
    write_cursor: Vec<u32>,
    cram_t01_cursor: Vec<u32>,
    cram_t2_cursor: Vec<u32>,
    normal_cram_kind: Vec<u8>,
    large_ids: Vec<u32>,
    normal_ids: Vec<u32>,
    grid_to_cram: Vec<i32>,

    // Cramming Morton-ordered f64 scratch (reused across ticks -> zero allocs)
    cram_orig: Vec<u32>,
    cram_x: Vec<f64>,
    cram_z: Vec<f64>,
    cram_half: Vec<f64>,
    cram_min_y: Vec<f64>,
    cram_max_y: Vec<f64>,
    cram_root: Vec<f64>,
    cram_push: Vec<f64>,
    cram_crowd: Vec<f64>,
    cram_tier2: Vec<u8>,
    cram_acc_x: Vec<f64>,
    cram_acc_z: Vec<f64>,
    cram_acc_c: Vec<f64>,
    cram_neighbors: Vec<i32>,
    cram_fallback: Vec<u8>,
    cram_cells: Vec<CramCell>,
    cram_large_pos: Vec<usize>,
}

impl SoaScratch {
    fn new() -> Self {
        Self {
            build_cells: Vec::with_capacity(512),
            cell_of: Vec::with_capacity(1024),
            cell_remap: Vec::with_capacity(512),
            write_cursor: Vec::with_capacity(512),
            cram_t01_cursor: Vec::with_capacity(512),
            cram_t2_cursor: Vec::with_capacity(512),
            normal_cram_kind: Vec::with_capacity(1024),
            large_ids: Vec::with_capacity(32),
            normal_ids: Vec::with_capacity(1024),
            grid_to_cram: Vec::with_capacity(512),
            cram_orig: Vec::with_capacity(1024),
            cram_x: Vec::with_capacity(1024),
            cram_z: Vec::with_capacity(1024),
            cram_half: Vec::with_capacity(1024),
            cram_min_y: Vec::with_capacity(1024),
            cram_max_y: Vec::with_capacity(1024),
            cram_root: Vec::with_capacity(1024),
            cram_push: Vec::with_capacity(1024),
            cram_crowd: Vec::with_capacity(1024),
            cram_tier2: Vec::with_capacity(1024),
            cram_acc_x: Vec::with_capacity(1024),
            cram_acc_z: Vec::with_capacity(1024),
            cram_acc_c: Vec::with_capacity(1024),
            cram_neighbors: Vec::with_capacity(1024),
            cram_fallback: Vec::with_capacity(1024),
            cram_cells: Vec::with_capacity(512),
            cram_large_pos: Vec::with_capacity(32),
        }
    }

    fn ensure_cram_capacity(&mut self, len: usize) {
        if self.cram_x.len() < len {
            self.cram_orig.resize(len, 0);
            self.cram_x.resize(len, 0.0);
            self.cram_z.resize(len, 0.0);
            self.cram_half.resize(len, 0.0);
            self.cram_min_y.resize(len, 0.0);
            self.cram_max_y.resize(len, 0.0);
            self.cram_root.resize(len, 0.0);
            self.cram_push.resize(len, 0.0);
            self.cram_crowd.resize(len, 0.0);
            self.cram_tier2.resize(len, 0);
            self.cram_acc_x.resize(len, 0.0);
            self.cram_acc_z.resize(len, 0.0);
            self.cram_acc_c.resize(len, 0.0);
            self.cram_neighbors.resize(len, 0);
            self.cram_fallback.resize(len, 0);
        }
    }
}

thread_local! {
    static SCRATCH: RefCell<SoaScratch> = RefCell::new(SoaScratch::new());
}

struct ColdViewsMut<'a> {
    _follow_range_sq: &'a mut [f32],
    nearest_player_dist_sq: &'a mut [f32],
    push_out_x: &'a mut [f32],
    push_out_z: &'a mut [f32],
    nearest_player_idx: &'a mut [i32],
    cramming_count: &'a mut [i32],
    neighbor_count: &'a mut [i32],
    dirty_flags: &'a mut [u8],
}

impl<'a> ColdViewsMut<'a> {
    unsafe fn from_raw(base: *mut u8, stride: usize) -> Self {
        let s4 = stride * 4;
        Self {
            _follow_range_sq: std::slice::from_raw_parts_mut(base as *mut f32, stride),
            nearest_player_dist_sq: std::slice::from_raw_parts_mut(base.add(s4) as *mut f32, stride),
            push_out_x: std::slice::from_raw_parts_mut(base.add(2 * s4) as *mut f32, stride),
            push_out_z: std::slice::from_raw_parts_mut(base.add(3 * s4) as *mut f32, stride),
            nearest_player_idx: std::slice::from_raw_parts_mut(base.add(4 * s4) as *mut i32, stride),
            cramming_count: std::slice::from_raw_parts_mut(base.add(5 * s4) as *mut i32, stride),
            neighbor_count: std::slice::from_raw_parts_mut(base.add(6 * s4) as *mut i32, stride),
            dirty_flags: std::slice::from_raw_parts_mut(base.add(7 * s4), stride),
        }
    }
}

struct GridViewsMut<'a> {
    header: &'a mut [u32],
    sorted_orig_id: &'a mut [u32],
    sorted_min_x: &'a mut [f32],
    sorted_min_y: &'a mut [f32],
    sorted_min_z: &'a mut [f32],
    sorted_max_x: &'a mut [f32],
    sorted_max_y: &'a mut [f32],
    sorted_max_z: &'a mut [f32],
    sorted_type_mask: &'a mut [u32],
    sorted_flags: &'a mut [u32],
    cell_cx: &'a mut [i32],
    cell_cz: &'a mut [i32],
    cell_start: &'a mut [u32],
    cell_end: &'a mut [u32],
    hash_table: &'a mut [i32],
}

impl<'a> GridViewsMut<'a> {
    unsafe fn from_raw(base: *mut u8, stride: usize, table_size: usize) -> Self {
        let s4 = stride * 4;
        let p = base.add(GRID_HEADER_BYTES);
        Self {
            header: std::slice::from_raw_parts_mut(base as *mut u32, 16),
            sorted_orig_id: std::slice::from_raw_parts_mut(p as *mut u32, stride),
            sorted_min_x: std::slice::from_raw_parts_mut(p.add(s4) as *mut f32, stride),
            sorted_min_y: std::slice::from_raw_parts_mut(p.add(2 * s4) as *mut f32, stride),
            sorted_min_z: std::slice::from_raw_parts_mut(p.add(3 * s4) as *mut f32, stride),
            sorted_max_x: std::slice::from_raw_parts_mut(p.add(4 * s4) as *mut f32, stride),
            sorted_max_y: std::slice::from_raw_parts_mut(p.add(5 * s4) as *mut f32, stride),
            sorted_max_z: std::slice::from_raw_parts_mut(p.add(6 * s4) as *mut f32, stride),
            sorted_type_mask: std::slice::from_raw_parts_mut(p.add(7 * s4) as *mut u32, stride),
            sorted_flags: std::slice::from_raw_parts_mut(p.add(8 * s4) as *mut u32, stride),
            cell_cx: std::slice::from_raw_parts_mut(p.add(9 * s4) as *mut i32, stride),
            cell_cz: std::slice::from_raw_parts_mut(p.add(10 * s4) as *mut i32, stride),
            cell_start: std::slice::from_raw_parts_mut(p.add(11 * s4) as *mut u32, stride),
            cell_end: std::slice::from_raw_parts_mut(p.add(12 * s4) as *mut u32, stride),
            hash_table: std::slice::from_raw_parts_mut(p.add(13 * s4) as *mut i32, table_size),
        }
    }
}

struct GridViews<'a> {
    sorted_orig_id: &'a [u32],
    sorted_min_x: &'a [f32],
    sorted_min_y: &'a [f32],
    sorted_min_z: &'a [f32],
    sorted_max_x: &'a [f32],
    sorted_max_y: &'a [f32],
    sorted_max_z: &'a [f32],
    sorted_type_mask: &'a [u32],
    cell_cx: &'a [i32],
    cell_cz: &'a [i32],
    cell_start: &'a [u32],
    cell_end: &'a [u32],
    hash_table: &'a [i32],
}

impl<'a> GridViews<'a> {
    unsafe fn from_raw(base: *const u8, stride: usize, table_size: usize) -> Self {
        let s4 = stride * 4;
        let p = base.add(GRID_HEADER_BYTES);
        Self {
            sorted_orig_id: std::slice::from_raw_parts(p as *const u32, stride),
            sorted_min_x: std::slice::from_raw_parts(p.add(s4) as *const f32, stride),
            sorted_min_y: std::slice::from_raw_parts(p.add(2 * s4) as *const f32, stride),
            sorted_min_z: std::slice::from_raw_parts(p.add(3 * s4) as *const f32, stride),
            sorted_max_x: std::slice::from_raw_parts(p.add(4 * s4) as *const f32, stride),
            sorted_max_y: std::slice::from_raw_parts(p.add(5 * s4) as *const f32, stride),
            sorted_max_z: std::slice::from_raw_parts(p.add(6 * s4) as *const f32, stride),
            sorted_type_mask: std::slice::from_raw_parts(p.add(7 * s4) as *const u32, stride),
            cell_cx: std::slice::from_raw_parts(p.add(9 * s4) as *const i32, stride),
            cell_cz: std::slice::from_raw_parts(p.add(10 * s4) as *const i32, stride),
            cell_start: std::slice::from_raw_parts(p.add(11 * s4) as *const u32, stride),
            cell_end: std::slice::from_raw_parts(p.add(12 * s4) as *const u32, stride),
            hash_table: std::slice::from_raw_parts(p.add(13 * s4) as *const i32, table_size),
        }
    }
}

#[allow(clippy::too_many_arguments)]
pub unsafe fn tick_batch(
    hot_ptr: *const u8,
    hot_cap: usize,
    cold_ptr: *mut u8,
    cold_cap: usize,
    grid_ptr: *mut u8,
    grid_cap: usize,
    players_ptr: *const u8,
    players_cap: usize,
    count: usize,
    player_count: usize,
    stride: usize,
    table_size: usize,
    max_players: usize,
    cell_size: f32,
    move_pad: f32,
    sleep_dist_sq: f32,
    batch_flags: u32,
) -> i32 {
    if hot_ptr.is_null() || cold_ptr.is_null() || grid_ptr.is_null() {
        return -1;
    }
    if stride < 64 || (stride & 63) != 0 || count > MAX_ENTITIES || count + 8 > stride {
        return -2;
    }
    if !table_size.is_power_of_two() || table_size < 64 {
        return -3;
    }
    if hot_cap < hot_bytes(stride) || cold_cap < cold_bytes(stride) || grid_cap < grid_bytes(stride, table_size) {
        return -4;
    }
    if player_count > 0 && (players_ptr.is_null() || player_count > max_players || players_cap < players_bytes(max_players)) {
        return -5;
    }
    if !cell_size.is_finite() || cell_size < 1.0 || !move_pad.is_finite() || move_pad < 0.0 {
        return -6;
    }

    let hot = std::slice::from_raw_parts(hot_ptr as *const HotRecord, count);
    let mut cold = ColdViewsMut::from_raw(cold_ptr, stride);

    // Compact L1-friendly active hash table size (<= table_size, load factor <= 0.5 always)
    let active_table_size = (count.saturating_mul(2))
        .next_power_of_two()
        .max(256)
        .min(table_size);
    let grid = GridViewsMut::from_raw(grid_ptr, stride, active_table_size);

    // Only clear dirty_flags & neighbor_count; push/cram reads are strictly gated on DIRTY_PUSH / DIRTY_CRAM
    cold.dirty_flags[..count].fill(0);
    cold.neighbor_count[..count].fill(0);

    if count == 0 {
        grid.header.fill(0);
        grid.header[0] = GRID_MAGIC;
        grid.header[5] = active_table_size as u32;
        grid.header[6] = cell_size.to_bits();
        grid.header[8] = move_pad.to_bits();
        grid.header[9] = stride as u32;
        return 0;
    }

    SCRATCH.with(|cell| {
        let mut sc = cell.borrow_mut();

        // ============================================================
        // Phase A: Single-Pass Morton / Z-order Spatial Index (1 hash table clear!)
        // ============================================================
        let inv_cell_f64 = 1.0 / (cell_size as f64);
        let max_normal_span = cell_size;
        let table_mask = active_table_size - 1;

        grid.hash_table.fill(-1);
        sc.build_cells.clear();
        sc.normal_ids.clear();
        sc.normal_cram_kind.clear();
        sc.large_ids.clear();
        sc.cell_of.clear();

        let do_cram = (batch_flags & BATCH_DO_CRAM) != 0;
        let mut max_normal_half: f32 = 0.0;
        let half_limit = (cell_size * 0.5) as f64;
        // Extra tiny safety pad covering f64->f32 rounding (1 ULP) + move_pad
        let pad_f32 = move_pad + 1.0e-3f32;

        for i in 0..count {
            let r = &hot[i];
            if !(r.x.is_finite() && r.z.is_finite()
                && r.min_x.is_finite() && r.max_x.is_finite()
                && r.min_z.is_finite() && r.max_z.is_finite()
                && r.box_min_y.is_finite() && r.box_max_y.is_finite())
            {
                sc.large_ids.push(i as u32);
                continue;
            }

            let span_x = r.max_x - r.min_x;
            let span_z = r.max_z - r.min_z;
            if span_x > max_normal_span || span_z > max_normal_span
                || !r.half_w.is_finite() || r.half_w > half_limit
                || (r.min_x as f64) < r.x - half_limit - 0.5 || (r.max_x as f64) > r.x + half_limit + 0.5
                || (r.min_z as f64) < r.z - half_limit - 0.5 || (r.max_z as f64) > r.z + half_limit + 0.5
            {
                sc.large_ids.push(i as u32);
                continue;
            }

            let est_half = (0.5 * span_x.max(span_z)).max(r.half_w as f32);
            if est_half > max_normal_half {
                max_normal_half = est_half;
            }

            let cx = cell_coord_f64(r.x, inv_cell_f64);
            let cz = cell_coord_f64(r.z, inv_cell_f64);

            let mut slot = hash_cell(cx, cz, table_mask);
            let mut cell_idx = None;
            for _ in 0..active_table_size {
                let entry = *grid.hash_table.get_unchecked(slot);
                if entry < 0 {
                    break;
                }
                let c = *sc.build_cells.get_unchecked(entry as usize);
                if c.cx == cx && c.cz == cz {
                    cell_idx = Some(entry as usize);
                    break;
                }
                slot = (slot + 1) & table_mask;
            }

            let idx = match cell_idx {
                Some(idx) => idx,
                None => {
                    let new_idx = sc.build_cells.len();
                    if new_idx >= stride {
                        sc.large_ids.push(i as u32);
                        continue;
                    }
                    sc.build_cells.push(BuildCell {
                        cx,
                        cz,
                        morton: morton2d(cx, cz),
                        count: 0,
                        cram_t01: 0,
                        cram_t2: 0,
                        orig_idx: new_idx as u32,
                        slot: slot as u32,
                    });
                    *grid.hash_table.get_unchecked_mut(slot) = new_idx as i32;
                    new_idx
                }
            };
            let bc = sc.build_cells.get_unchecked_mut(idx);
            bc.count += 1;
            let mut ckind = 0u8;
            if do_cram {
                let f = r.flags;
                if (f & FLAG_ALIVE) != 0 && (f & FLAG_NO_PHYSICS) == 0 {
                    let is_mob = (f & FLAG_IS_MOB) != 0;
                    if (is_mob || (f & (FLAG_PUSHABLE | FLAG_VEHICLE)) != 0)
                        && r.half_w >= 0.0 && r.box_min_y <= r.box_max_y
                    {
                        let tier = (f & TIER_MASK) >> TIER_SHIFT;
                        if !is_mob || tier == TIER_2 {
                            bc.cram_t2 += 1;
                            ckind = 2;
                        } else {
                            bc.cram_t01 += 1;
                            ckind = 1;
                        }
                    }
                }
            }
            sc.normal_ids.push(i as u32);
            sc.normal_cram_kind.push(ckind);
            sc.cell_of.push(idx as u32);
        }

        let num_cells = sc.build_cells.len();
        let normal_count = sc.normal_ids.len();
        let large_count = sc.large_ids.len();

        // Sort unique occupied cells by 2D Morton code & remap hash table IN PLACE (zero re-clear/rehash!)
        sc.build_cells.sort_unstable_by_key(|c| c.morton);
        sc.cell_remap.resize(num_cells, 0);
        sc.write_cursor.resize(num_cells, 0);
        if do_cram {
            sc.ensure_cram_capacity(normal_count + large_count + CRAM_PAD);
            sc.cram_cells.clear();
            sc.cram_large_pos.clear();
            sc.grid_to_cram.resize(num_cells, -1);
            sc.cram_t01_cursor.resize(num_cells, 0);
            sc.cram_t2_cursor.resize(num_cells, 0);
        }

        let mut offset = 0u32;
        let mut cram_off = 0usize;
        for sorted_ci in 0..num_cells {
            let c = sc.build_cells[sorted_ci];
            sc.cell_remap[c.orig_idx as usize] = sorted_ci as u32;
            grid.cell_cx[sorted_ci] = c.cx;
            grid.cell_cz[sorted_ci] = c.cz;
            grid.cell_start[sorted_ci] = offset;
            sc.write_cursor[sorted_ci] = offset;
            offset += c.count;
            grid.cell_end[sorted_ci] = offset;
            // Probe chain intact -> just update stored cell index at recorded slot!
            *grid.hash_table.get_unchecked_mut(c.slot as usize) = sorted_ci as i32;

            if do_cram {
                let n01 = c.cram_t01 as usize;
                let nt2 = c.cram_t2 as usize;
                if n01 + nt2 > 0 {
                    let c_start = cram_off;
                    let t2_start = c_start + n01;
                    let c_end = t2_start + nt2;
                    sc.cram_t01_cursor[sorted_ci] = c_start as u32;
                    sc.cram_t2_cursor[sorted_ci] = t2_start as u32;
                    let cc_idx = sc.cram_cells.len();
                    sc.cram_cells.push(CramCell {
                        cx: c.cx,
                        cz: c.cz,
                        start: c_start,
                        t2_start,
                        end: c_end,
                    });
                    sc.grid_to_cram[sorted_ci] = cc_idx as i32;
                    cram_off = c_end;
                } else {
                    sc.grid_to_cram[sorted_ci] = -1;
                }
            }
        }
        let normal_cram_end = cram_off;

        // Fused Single-Pass Sequential Scatter: reads hot[orig] ONCE in linear order (100% L1 prefetched!)
        // and populates BOTH grid.sorted_* AND Morton-partitioned sc.cram_* simultaneously!
        for k in 0..normal_count {
            let orig = *sc.normal_ids.get_unchecked(k) as usize;
            let sorted_ci = *sc.cell_remap.get_unchecked(*sc.cell_of.get_unchecked(k) as usize) as usize;
            let pos = *sc.write_cursor.get_unchecked(sorted_ci) as usize;
            *sc.write_cursor.get_unchecked_mut(sorted_ci) = (pos + 1) as u32;

            let r = hot.get_unchecked(orig);
            *grid.sorted_orig_id.get_unchecked_mut(pos) = orig as u32;
            *grid.sorted_min_x.get_unchecked_mut(pos) = r.min_x - pad_f32;
            *grid.sorted_min_y.get_unchecked_mut(pos) = (r.box_min_y as f32) - pad_f32;
            *grid.sorted_min_z.get_unchecked_mut(pos) = r.min_z - pad_f32;
            *grid.sorted_max_x.get_unchecked_mut(pos) = r.max_x + pad_f32;
            *grid.sorted_max_y.get_unchecked_mut(pos) = (r.box_max_y as f32) + pad_f32;
            *grid.sorted_max_z.get_unchecked_mut(pos) = r.max_z + pad_f32;
            *grid.sorted_type_mask.get_unchecked_mut(pos) = r.type_mask;
            *grid.sorted_flags.get_unchecked_mut(pos) = r.flags;

            let ckind = *sc.normal_cram_kind.get_unchecked(k);
            if ckind != 0 {
                let cpos = if ckind == 1 {
                    let cp = *sc.cram_t01_cursor.get_unchecked(sorted_ci) as usize;
                    *sc.cram_t01_cursor.get_unchecked_mut(sorted_ci) = (cp + 1) as u32;
                    cp
                } else {
                    let cp = *sc.cram_t2_cursor.get_unchecked(sorted_ci) as usize;
                    *sc.cram_t2_cursor.get_unchecked_mut(sorted_ci) = (cp + 1) as u32;
                    cp
                };
                let f = r.flags;
                let pushable = (f & FLAG_PUSHABLE) != 0;
                let vehicle = (f & FLAG_VEHICLE) != 0;
                *sc.cram_orig.get_unchecked_mut(cpos) = orig as u32;
                *sc.cram_x.get_unchecked_mut(cpos) = r.x;
                *sc.cram_z.get_unchecked_mut(cpos) = r.z;
                *sc.cram_half.get_unchecked_mut(cpos) = r.half_w;
                *sc.cram_min_y.get_unchecked_mut(cpos) = r.box_min_y;
                *sc.cram_max_y.get_unchecked_mut(cpos) = r.box_max_y;
                *sc.cram_root.get_unchecked_mut(cpos) = r.root_id as f64;
                *sc.cram_push.get_unchecked_mut(cpos) = if ckind == 1 && pushable && !vehicle { 1.0 } else { 0.0 };
                *sc.cram_crowd.get_unchecked_mut(cpos) = if pushable && (f & FLAG_PASSENGER) == 0 { 1.0 } else { 0.0 };
                *sc.cram_tier2.get_unchecked_mut(cpos) = if ckind == 2 { 1 } else { 0 };
            }
        }

        // Append large entities right after normal entities
        for (k, &orig_u32) in sc.large_ids.iter().enumerate() {
            let orig = orig_u32 as usize;
            let pos = normal_count + k;
            let r = &hot[orig];
            grid.sorted_orig_id[pos] = orig_u32;
            grid.sorted_min_x[pos] = r.min_x - pad_f32;
            grid.sorted_min_y[pos] = (r.box_min_y as f32) - pad_f32;
            grid.sorted_min_z[pos] = r.min_z - pad_f32;
            grid.sorted_max_x[pos] = r.max_x + pad_f32;
            grid.sorted_max_y[pos] = (r.box_max_y as f32) + pad_f32;
            grid.sorted_max_z[pos] = r.max_z + pad_f32;
            grid.sorted_type_mask[pos] = r.type_mask;
            grid.sorted_flags[pos] = r.flags;
        }

        // Poison SIMD tail padding slots
        let total_indexed = normal_count + large_count;
        let pad_end = (total_indexed + 8).min(stride);
        for pos in total_indexed..pad_end {
            grid.sorted_orig_id[pos] = 0;
            grid.sorted_min_x[pos] = f32::INFINITY;
            grid.sorted_min_y[pos] = f32::INFINITY;
            grid.sorted_min_z[pos] = f32::INFINITY;
            grid.sorted_max_x[pos] = f32::NEG_INFINITY;
            grid.sorted_max_y[pos] = f32::NEG_INFINITY;
            grid.sorted_max_z[pos] = f32::NEG_INFINITY;
            grid.sorted_type_mask[pos] = 0;
            grid.sorted_flags[pos] = 0;
        }

        grid.header.fill(0);
        grid.header[0] = GRID_MAGIC;
        grid.header[1] = count as u32;
        grid.header[2] = normal_count as u32;
        grid.header[3] = large_count as u32;
        grid.header[4] = num_cells as u32;
        grid.header[5] = active_table_size as u32;
        grid.header[6] = cell_size.to_bits();
        grid.header[7] = max_normal_half.to_bits();
        grid.header[8] = pad_f32.to_bits();
        grid.header[9] = stride as u32;

        // ============================================================
        // Phase B: SIMD Cramming + Repulsion (already packed in fused pass above!)
        // ============================================================
        let mut pushed_cnt = 0u32;
        let mut crammed_cnt = 0u32;
        if do_cram {
            let (p, c) = compute_cramming_from_morton(
                hot,
                &mut cold,
                &grid,
                &mut sc,
                normal_count,
                large_count,
                normal_cram_end,
                active_table_size,
            );
            pushed_cnt = p;
            crammed_cnt = c;
        }

        // ============================================================
        // Phase C: Batch NearestPlayer
        // ============================================================
        if (batch_flags & BATCH_DO_NEAREST) != 0 {
            if player_count == 0 {
                cold.nearest_player_idx[..count].fill(-1);
                cold.nearest_player_dist_sq[..count].fill(f32::MAX);
            } else {
                let px = std::slice::from_raw_parts(players_ptr as *const f64, max_players);
                let py = std::slice::from_raw_parts(players_ptr.add(max_players * 8) as *const f64, max_players);
                let pz = std::slice::from_raw_parts(players_ptr.add(max_players * 16) as *const f64, max_players);
                compute_nearest_players(
                    hot,
                    &mut cold,
                    &px[..player_count],
                    &py[..player_count],
                    &pz[..player_count],
                    count,
                );
            }
        }

        // ============================================================
        // Phase D: Soft Adaptive Sleep (Tier 0 idle isolated mobs)
        // ============================================================
        let mut sleeping_cnt = 0u32;
        if (batch_flags & BATCH_DO_SLEEP) != 0
            && (player_count > 0 || (batch_flags & BATCH_SLEEP_NO_PLAYERS) != 0)
        {
            let req_bits = FLAG_ALIVE | FLAG_ON_GROUND | FLAG_IS_MOB;
            let forbid_bits = FLAG_NO_PHYSICS
                | FLAG_VEHICLE
                | FLAG_PASSENGER
                | FLAG_IN_FLUID
                | FLAG_HAS_TARGET
                | FLAG_WAKE_LOCK
                | FLAG_MOVING
                | TIER_MASK;

            for i in 0..count {
                if (hot[i].flags & (req_bits | forbid_bits)) != req_bits {
                    continue;
                }
                if cold.neighbor_count[i] != 0 || (cold.dirty_flags[i] & DIRTY_CRAM) != 0 {
                    continue;
                }
                if player_count > 0 && cold.nearest_player_dist_sq[i] <= sleep_dist_sq {
                    continue;
                }
                cold.dirty_flags[i] |= DIRTY_IDLE_SLEEP;
                sleeping_cnt += 1;
            }
        }

        grid.header[10] = pushed_cnt;
        grid.header[11] = crammed_cnt;
        grid.header[12] = sleeping_cnt;
        0
    })
}

#[allow(clippy::too_many_arguments)]
fn compute_cramming_from_morton(
    hot: &[HotRecord],
    cold: &mut ColdViewsMut<'_>,
    grid: &GridViewsMut<'_>,
    sc: &mut SoaScratch,
    normal_count: usize,
    large_count: usize,
    normal_cram_end: usize,
    active_table_size: usize,
) -> (u32, u32) {
    let table_mask = active_table_size - 1;
    let mut pos = normal_cram_end;

    // Large cramming entities
    for k in 0..large_count {
        let orig = grid.sorted_orig_id[normal_count + k] as usize;
        let r = &hot[orig];
        let f = r.flags;
        if (f & FLAG_ALIVE) == 0 || (f & FLAG_NO_PHYSICS) != 0 {
            continue;
        }
        let is_mob = (f & FLAG_IS_MOB) != 0;
        let pushable = (f & FLAG_PUSHABLE) != 0;
        let vehicle = (f & FLAG_VEHICLE) != 0;
        if !is_mob && !pushable && !vehicle {
            continue;
        }
        if !(r.x.is_finite() && r.z.is_finite() && r.half_w.is_finite() && r.half_w >= 0.0
            && r.box_min_y.is_finite() && r.box_max_y.is_finite() && r.box_min_y <= r.box_max_y)
        {
            continue;
        }
        let tier = (f & TIER_MASK) >> TIER_SHIFT;
        let is_tier2 = if !is_mob || tier == TIER_2 { 1u8 } else { 0u8 };

        sc.cram_orig[pos] = orig as u32;
        sc.cram_x[pos] = r.x;
        sc.cram_z[pos] = r.z;
        sc.cram_half[pos] = r.half_w;
        sc.cram_min_y[pos] = r.box_min_y;
        sc.cram_max_y[pos] = r.box_max_y;
        sc.cram_root[pos] = r.root_id as f64;
        sc.cram_push[pos] = if pushable && !vehicle && is_tier2 == 0 { 1.0 } else { 0.0 };
        sc.cram_crowd[pos] = if pushable && (f & FLAG_PASSENGER) == 0 { 1.0 } else { 0.0 };
        sc.cram_tier2[pos] = is_tier2;
        sc.cram_large_pos.push(pos);
        pos += 1;
    }

    let total_cram = pos;
    if total_cram == 0 {
        return (0, 0);
    }

    // Tight SIMD-friendly bulk zero of accumulators (instead of scattered per-entity writes!)
    let pad_end = total_cram + CRAM_PAD;
    sc.cram_acc_x[..pad_end].fill(0.0);
    sc.cram_acc_z[..pad_end].fill(0.0);
    sc.cram_acc_c[..pad_end].fill(0.0);
    sc.cram_neighbors[..total_cram].fill(0);
    sc.cram_fallback[..total_cram].fill(0);

    for p in total_cram..pad_end {
        sc.cram_x[p] = 0.0;
        sc.cram_z[p] = 0.0;
        sc.cram_half[p] = 0.0;
        sc.cram_min_y[p] = 0.0;
        sc.cram_max_y[p] = 0.0;
        sc.cram_root[p] = 0.0;
        sc.cram_push[p] = 0.0;
        sc.cram_crowd[p] = 0.0;
        sc.cram_tier2[p] = 0;
    }

    run_cram_cells_dispatch(sc, grid.hash_table, grid.cell_cx, grid.cell_cz, table_mask);

    if !sc.cram_large_pos.is_empty() {
        let large_start = normal_cram_end;
        for li in large_start..total_cram {
            for j in 0..li {
                cram_scalar_pair::<true>(sc, li, j);
            }
        }
    }

    let mut pushed_cnt = 0u32;
    let mut crammed_cnt = 0u32;
    for p in 0..total_cram {
        let orig = sc.cram_orig[p] as usize;
        cold.neighbor_count[orig] = sc.cram_neighbors[p];
        if sc.cram_tier2[p] != 0 {
            continue;
        }
        if sc.cram_fallback[p] != 0 {
            cold.dirty_flags[orig] |= DIRTY_FALLBACK_PUSH;
            continue;
        }
        let px = (sc.cram_acc_x[p] * VANILLA_PAIR_FACTOR) as f32;
        let pz = (sc.cram_acc_z[p] * VANILLA_PAIR_FACTOR) as f32;
        let c = sc.cram_acc_c[p] as i32;
        let mut dirty = cold.dirty_flags[orig];
        if px != 0.0 || pz != 0.0 {
            cold.push_out_x[orig] = px;
            cold.push_out_z[orig] = pz;
            dirty |= DIRTY_PUSH;
            pushed_cnt += 1;
        }
        if c > 0 {
            cold.cramming_count[orig] = c;
            dirty |= DIRTY_CRAM;
            crammed_cnt += 1;
        }
        cold.dirty_flags[orig] = dirty;
    }

    (pushed_cnt, crammed_cnt)
}

#[inline]
fn find_cram_cell_shared(
    cram_cells: &[CramCell],
    grid_to_cram: &[i32],
    grid_table: &[i32],
    grid_cx: &[i32],
    grid_cz: &[i32],
    mask: usize,
    cx: i32,
    cz: i32,
) -> Option<CramCell> {
    let mut slot = hash_cell(cx, cz, mask);
    for _ in 0..grid_table.len() {
        let entry = unsafe { *grid_table.get_unchecked(slot) };
        if entry < 0 {
            return None;
        }
        let gi = entry as usize;
        if unsafe { *grid_cx.get_unchecked(gi) == cx && *grid_cz.get_unchecked(gi) == cz } {
            let cc = unsafe { *grid_to_cram.get_unchecked(gi) };
            return if cc >= 0 { Some(unsafe { *cram_cells.get_unchecked(cc as usize) }) } else { None };
        }
        slot = (slot + 1) & mask;
    }
    None
}

#[inline]
fn cram_scalar_pair<const COUNT_NEIGHBOR: bool>(sc: &mut SoaScratch, i: usize, j: usize) {
    let dx = sc.cram_x[j] - sc.cram_x[i];
    let dz = sc.cram_z[j] - sc.cram_z[i];
    let half_sum = sc.cram_half[i] + sc.cram_half[j];
    if dx.abs() >= half_sum || dz.abs() >= half_sum {
        return;
    }
    if !(sc.cram_min_y[i] < sc.cram_max_y[j] && sc.cram_min_y[j] < sc.cram_max_y[i]) {
        return;
    }
    if sc.cram_root[i] == sc.cram_root[j] {
        return;
    }

    if COUNT_NEIGHBOR {
        sc.cram_neighbors[i] += 1;
        sc.cram_neighbors[j] += 1;
    }

    let t2_i = sc.cram_tier2[i] != 0;
    let t2_j = sc.cram_tier2[j] != 0;
    if t2_i || t2_j {
        if !t2_i {
            sc.cram_fallback[i] = 1;
        }
        if !t2_j {
            sc.cram_fallback[j] = 1;
        }
        return;
    }

    sc.cram_acc_c[i] += sc.cram_crowd[j];
    sc.cram_acc_c[j] += sc.cram_crowd[i];

    let f = dx.abs().max(dz.abs());
    if f < MIN_CONTACT {
        return;
    }
    let sqrt_f = f.sqrt();
    let g = (1.0 / sqrt_f).min(1.0);
    let scale = g * PUSH_SCALE / sqrt_f;
    let pdx = dx * scale;
    let pdz = dz * scale;

    sc.cram_acc_x[i] -= pdx * sc.cram_push[i];
    sc.cram_acc_z[i] -= pdz * sc.cram_push[i];
    sc.cram_acc_x[j] += pdx * sc.cram_push[j];
    sc.cram_acc_z[j] += pdz * sc.cram_push[j];
}

fn run_cram_cells_dispatch(
    sc: &mut SoaScratch,
    grid_table: &[i32],
    grid_cx: &[i32],
    grid_cz: &[i32],
    table_mask: usize,
) {
    #[cfg(target_arch = "x86_64")]
    unsafe {
        match simd::active() {
            simd::LEVEL_AVX512 => {
                cram_cells_avx512(sc, grid_table, grid_cx, grid_cz, table_mask);
                return;
            }
            simd::LEVEL_AVX2 => {
                cram_cells_avx2(sc, grid_table, grid_cx, grid_cz, table_mask);
                return;
            }
            simd::LEVEL_SSE2 => {
                cram_cells_sse2(sc, grid_table, grid_cx, grid_cz, table_mask);
                return;
            }
            _ => {}
        }
    }
    cram_cells_scalar(sc, grid_table, grid_cx, grid_cz, table_mask);
}

fn cram_cells_scalar(
    sc: &mut SoaScratch,
    grid_table: &[i32],
    grid_cx: &[i32],
    grid_cz: &[i32],
    table_mask: usize,
) {
    const FORWARD: [(i32, i32); 4] = [(1, 0), (-1, 1), (0, 1), (1, 1)];
    let n_cells = sc.cram_cells.len();
    for ci in 0..n_cells {
        let cell = sc.cram_cells[ci];
        let cell_len = (cell.end - cell.start) as i32;
        if cell_len > 1 {
            for i in cell.start..cell.end {
                sc.cram_neighbors[i] += cell_len - 1;
            }
        }
        for i in cell.start..cell.end {
            for j in (i + 1)..cell.end {
                cram_scalar_pair::<false>(sc, i, j);
            }
        }
        for &(ox, oz) in &FORWARD {
            let Some(other) = find_cram_cell_shared(
                &sc.cram_cells, &sc.grid_to_cram, grid_table, grid_cx, grid_cz,
                table_mask, cell.cx.wrapping_add(ox), cell.cz.wrapping_add(oz),
            ) else {
                continue;
            };
            let other_len = (other.end - other.start) as i32;
            for i in cell.start..cell.end {
                sc.cram_neighbors[i] += other_len;
            }
            for j in other.start..other.end {
                sc.cram_neighbors[j] += cell_len;
            }
            for i in cell.start..cell.end {
                for j in other.start..other.end {
                    cram_scalar_pair::<false>(sc, i, j);
                }
            }
        }
    }
}

#[cfg(target_arch = "x86_64")]
#[target_feature(enable = "avx512f")]
unsafe fn cram_cells_avx512(
    sc: &mut SoaScratch,
    grid_table: &[i32],
    grid_cx: &[i32],
    grid_cz: &[i32],
    table_mask: usize,
) {
    cram_cells_simd::<simd::Avx512>(sc, grid_table, grid_cx, grid_cz, table_mask);
}

#[cfg(target_arch = "x86_64")]
#[target_feature(enable = "avx2")]
unsafe fn cram_cells_avx2(
    sc: &mut SoaScratch,
    grid_table: &[i32],
    grid_cx: &[i32],
    grid_cz: &[i32],
    table_mask: usize,
) {
    cram_cells_simd::<simd::Avx2>(sc, grid_table, grid_cx, grid_cz, table_mask);
}

#[cfg(target_arch = "x86_64")]
unsafe fn cram_cells_sse2(
    sc: &mut SoaScratch,
    grid_table: &[i32],
    grid_cx: &[i32],
    grid_cz: &[i32],
    table_mask: usize,
) {
    cram_cells_simd::<simd::Sse2>(sc, grid_table, grid_cx, grid_cz, table_mask);
}

#[cfg(target_arch = "x86_64")]
#[inline(always)]
unsafe fn cram_cells_simd<S: Simd>(
    sc: &mut SoaScratch,
    grid_table: &[i32],
    grid_cx: &[i32],
    grid_cz: &[i32],
    table_mask: usize,
) {
    const FORWARD: [(i32, i32); 4] = [(1, 0), (-1, 1), (0, 1), (1, 1)];
    let n_cells = sc.cram_cells.len();

    let x_p = sc.cram_x.as_ptr();
    let z_p = sc.cram_z.as_ptr();
    let h_p = sc.cram_half.as_ptr();
    let min_y_p = sc.cram_min_y.as_ptr();
    let max_y_p = sc.cram_max_y.as_ptr();
    let root_p = sc.cram_root.as_ptr();
    let push_p = sc.cram_push.as_ptr();
    let crowd_p = sc.cram_crowd.as_ptr();
    let tier2_p = sc.cram_tier2.as_ptr();
    let acc_x_p = sc.cram_acc_x.as_mut_ptr();
    let acc_z_p = sc.cram_acc_z.as_mut_ptr();
    let acc_c_p = sc.cram_acc_c.as_mut_ptr();
    let neigh_p = sc.cram_neighbors.as_mut_ptr();
    let fall_p = sc.cram_fallback.as_mut_ptr();

    let min_contact = S::splat(MIN_CONTACT);
    let one = S::splat(1.0);
    let scale = S::splat(PUSH_SCALE);

    for ci in 0..n_cells {
        let cell = sc.cram_cells[ci];
        let cell_len = (cell.end - cell.start) as i32;
        if cell_len > 1 {
            for i in cell.start..cell.end {
                *neigh_p.add(i) += cell_len - 1;
            }
        }

        // Tier 0/1 vs Tier 0/1 inside cell ALWAYS run full SIMD!
        for i in cell.start..cell.t2_start {
            cram_one_vs_range::<S>(
                x_p, z_p, h_p, min_y_p, max_y_p, root_p, push_p, crowd_p,
                acc_x_p, acc_z_p, acc_c_p, i, i + 1, cell.t2_start, min_contact, one, scale,
            );
        }
        // Only Tier 2 entities check scalar fallback overlap against Tier 0/1
        if cell.t2_start < cell.end {
            for t2 in cell.t2_start..cell.end {
                for j in cell.start..cell.t2_start {
                    cram_scalar_pair_raw(
                        x_p, z_p, h_p, min_y_p, max_y_p, root_p, push_p, crowd_p, tier2_p,
                        acc_x_p, acc_z_p, acc_c_p, fall_p, t2, j,
                    );
                }
            }
        }

        for &(ox, oz) in &FORWARD {
            let Some(other) = find_cram_cell_shared(
                &sc.cram_cells, &sc.grid_to_cram, grid_table, grid_cx, grid_cz,
                table_mask, cell.cx.wrapping_add(ox), cell.cz.wrapping_add(oz),
            ) else {
                continue;
            };
            let other_len = (other.end - other.start) as i32;
            for i in cell.start..cell.end {
                *neigh_p.add(i) += other_len;
            }
            for j in other.start..other.end {
                *neigh_p.add(j) += cell_len;
            }
            // Tier 0/1 vs Tier 0/1 across neighbor cells ALWAYS run full SIMD!
            if other.start < other.t2_start {
                for i in cell.start..cell.t2_start {
                    cram_one_vs_range::<S>(
                        x_p, z_p, h_p, min_y_p, max_y_p, root_p, push_p, crowd_p,
                        acc_x_p, acc_z_p, acc_c_p, i, other.start, other.t2_start, min_contact, one, scale,
                    );
                }
            }
            if cell.t2_start < cell.end && other.start < other.t2_start {
                for t2 in cell.t2_start..cell.end {
                    for j in other.start..other.t2_start {
                        cram_scalar_pair_raw(
                            x_p, z_p, h_p, min_y_p, max_y_p, root_p, push_p, crowd_p, tier2_p,
                            acc_x_p, acc_z_p, acc_c_p, fall_p, t2, j,
                        );
                    }
                }
            }
            if other.t2_start < other.end && cell.start < cell.t2_start {
                for t2 in other.t2_start..other.end {
                    for i in cell.start..cell.t2_start {
                        cram_scalar_pair_raw(
                            x_p, z_p, h_p, min_y_p, max_y_p, root_p, push_p, crowd_p, tier2_p,
                            acc_x_p, acc_z_p, acc_c_p, fall_p, t2, i,
                        );
                    }
                }
            }
        }
    }
}

#[inline(always)]
#[allow(clippy::too_many_arguments)]
unsafe fn cram_scalar_pair_raw(
    x_p: *const f64,
    z_p: *const f64,
    h_p: *const f64,
    min_y_p: *const f64,
    max_y_p: *const f64,
    root_p: *const f64,
    push_p: *const f64,
    crowd_p: *const f64,
    tier2_p: *const u8,
    acc_x_p: *mut f64,
    acc_z_p: *mut f64,
    acc_c_p: *mut f64,
    fall_p: *mut u8,
    i: usize,
    j: usize,
) {
    let dx = *x_p.add(j) - *x_p.add(i);
    let dz = *z_p.add(j) - *z_p.add(i);
    let hs = *h_p.add(i) + *h_p.add(j);
    if dx.abs() >= hs || dz.abs() >= hs {
        return;
    }
    if !(*min_y_p.add(i) < *max_y_p.add(j) && *min_y_p.add(j) < *max_y_p.add(i)) {
        return;
    }
    if *root_p.add(i) == *root_p.add(j) {
        return;
    }
    let t2_i = *tier2_p.add(i) != 0;
    let t2_j = *tier2_p.add(j) != 0;
    if t2_i || t2_j {
        if !t2_i {
            *fall_p.add(i) = 1;
        }
        if !t2_j {
            *fall_p.add(j) = 1;
        }
        return;
    }
    *acc_c_p.add(i) += *crowd_p.add(j);
    *acc_c_p.add(j) += *crowd_p.add(i);

    let f = dx.abs().max(dz.abs());
    if f < MIN_CONTACT {
        return;
    }
    let sqrt_f = f.sqrt();
    let g = (1.0 / sqrt_f).min(1.0);
    let s = g * PUSH_SCALE / sqrt_f;
    let pdx = dx * s;
    let pdz = dz * s;
    *acc_x_p.add(i) -= pdx * *push_p.add(i);
    *acc_z_p.add(i) -= pdz * *push_p.add(i);
    *acc_x_p.add(j) += pdx * *push_p.add(j);
    *acc_z_p.add(j) += pdz * *push_p.add(j);
}

#[cfg(target_arch = "x86_64")]
#[inline(always)]
#[allow(clippy::too_many_arguments)]
unsafe fn cram_one_vs_range<S: Simd>(
    x_p: *const f64,
    z_p: *const f64,
    h_p: *const f64,
    min_y_p: *const f64,
    max_y_p: *const f64,
    root_p: *const f64,
    push_p: *const f64,
    crowd_p: *const f64,
    acc_x_p: *mut f64,
    acc_z_p: *mut f64,
    acc_c_p: *mut f64,
    i: usize,
    start: usize,
    end: usize,
    min_contact: S::V,
    one: S::V,
    scale: S::V,
) {
    if start >= end {
        return;
    }
    let xi = S::splat(*x_p.add(i));
    let zi = S::splat(*z_p.add(i));
    let hi = S::splat(*h_p.add(i));
    let min_yi = S::splat(*min_y_p.add(i));
    let max_yi = S::splat(*max_y_p.add(i));
    let root_i = S::splat(*root_p.add(i));
    let push_i = S::splat(*push_p.add(i));
    let crowd_i = S::splat(*crowd_p.add(i));

    let mut sum_x = S::splat(0.0);
    let mut sum_z = S::splat(0.0);
    let mut sum_c = S::splat(0.0);

    let mut j = start;
    while j < end {
        let rem = end - j;
        let dx = S::sub(S::load(x_p.add(j)), xi);
        let dz = S::sub(S::load(z_p.add(j)), zi);
        let adx = S::abs(dx);
        let adz = S::abs(dz);
        let hs = S::add(hi, S::load(h_p.add(j)));

        let mut ov = S::and(S::lt(adx, hs), S::lt(adz, hs));
        ov = S::and(ov, S::lt(min_yi, S::load(max_y_p.add(j))));
        ov = S::and(ov, S::lt(S::load(min_y_p.add(j)), max_yi));
        ov = S::and(ov, S::ne(root_i, S::load(root_p.add(j))));
        if rem < S::LANES {
            ov = S::and(ov, S::head(rem));
        }

        if S::bits(ov) != 0 {
            sum_c = S::add(sum_c, S::select(ov, S::load(crowd_p.add(j))));
            let cj = S::add(S::load(acc_c_p.add(j)), S::select(ov, crowd_i));
            S::store(acc_c_p.add(j), cj);

            let f = S::max(adx, adz);
            let mv = S::and(ov, S::ge(f, min_contact));
            if S::bits(mv) != 0 {
                let sf = S::sqrt(S::max(f, min_contact));
                let g = S::min(one, S::div(one, sf));
                let coeff = S::div(S::mul(g, scale), sf);
                let pdx = S::select(mv, S::mul(dx, coeff));
                let pdz = S::select(mv, S::mul(dz, coeff));

                sum_x = S::sub(sum_x, S::mul(pdx, push_i));
                sum_z = S::sub(sum_z, S::mul(pdz, push_i));

                let pj = S::load(push_p.add(j));
                S::store(acc_x_p.add(j), S::add(S::load(acc_x_p.add(j)), S::mul(pdx, pj)));
                S::store(acc_z_p.add(j), S::add(S::load(acc_z_p.add(j)), S::mul(pdz, pj)));
            }
        }
        j += S::LANES;
    }

    *acc_x_p.add(i) += S::hsum(sum_x);
    *acc_z_p.add(i) += S::hsum(sum_z);
    *acc_c_p.add(i) += S::hsum(sum_c);
}

// =========================================================================
// Phase C: Batch NearestPlayer (AVX2 over player list per entity)
// =========================================================================

fn compute_nearest_players(
    hot: &[HotRecord],
    cold: &mut ColdViewsMut<'_>,
    px: &[f64],
    py: &[f64],
    pz: &[f64],
    count: usize,
) {
    let p_len = px.len();
    #[cfg(target_arch = "x86_64")]
    unsafe {
        if p_len >= 4 && simd::active() >= simd::LEVEL_AVX2 {
            nearest_players_avx2_players(hot, cold, px, py, pz, count);
            return;
        }
    }
    for i in 0..count {
        let r = &hot[i];
        let mut best_d2 = f64::MAX;
        let mut best_idx = -1i32;
        for p in 0..p_len {
            let dx = r.x - px[p];
            let dy = r.y - py[p];
            let dz = r.z - pz[p];
            let d2 = dx * dx + dy * dy + dz * dz;
            if d2 < best_d2 {
                best_d2 = d2;
                best_idx = p as i32;
            }
        }
        cold.nearest_player_idx[i] = best_idx;
        cold.nearest_player_dist_sq[i] = if best_idx >= 0 { best_d2 as f32 } else { f32::MAX };
        if best_idx >= 0 {
            cold.dirty_flags[i] |= DIRTY_NEAREST_PLAYER;
        }
    }
}

#[cfg(target_arch = "x86_64")]
#[target_feature(enable = "avx2")]
unsafe fn nearest_players_avx2_players(
    hot: &[HotRecord],
    cold: &mut ColdViewsMut<'_>,
    px: &[f64],
    py: &[f64],
    pz: &[f64],
    count: usize,
) {
    use core::arch::x86_64::*;
    let p_len = px.len();
    let px_p = px.as_ptr();
    let py_p = py.as_ptr();
    let pz_p = pz.as_ptr();

    for i in 0..count {
        let r = hot.get_unchecked(i);
        let ex = _mm256_set1_pd(r.x);
        let ey = _mm256_set1_pd(r.y);
        let ez = _mm256_set1_pd(r.z);
        let mut best_v = _mm256_set1_pd(f64::MAX);
        let mut best_idx_v = _mm_set1_epi32(-1);
        let mut p = 0usize;
        while p + 4 <= p_len {
            let dx = _mm256_sub_pd(ex, _mm256_loadu_pd(px_p.add(p)));
            let dy = _mm256_sub_pd(ey, _mm256_loadu_pd(py_p.add(p)));
            let dz = _mm256_sub_pd(ez, _mm256_loadu_pd(pz_p.add(p)));
            let d2 = _mm256_add_pd(
                _mm256_mul_pd(dx, dx),
                _mm256_add_pd(_mm256_mul_pd(dy, dy), _mm256_mul_pd(dz, dz)),
            );
            let cmp = _mm256_cmp_pd::<_CMP_LT_OQ>(d2, best_v);
            let mask = _mm256_movemask_pd(cmp);
            if mask != 0 {
                best_v = _mm256_blendv_pd(best_v, d2, cmp);
                let idx_cand = _mm_setr_epi32(p as i32, (p + 1) as i32, (p + 2) as i32, (p + 3) as i32);
                let m32 = _mm_setr_epi32(
                    if (mask & 1) != 0 { -1 } else { 0 },
                    if (mask & 2) != 0 { -1 } else { 0 },
                    if (mask & 4) != 0 { -1 } else { 0 },
                    if (mask & 8) != 0 { -1 } else { 0 },
                );
                best_idx_v = _mm_or_si128(_mm_and_si128(m32, idx_cand), _mm_andnot_si128(m32, best_idx_v));
            }
            p += 4;
        }
        let mut ds = [0.0f64; 4];
        let mut idxs = [0i32; 4];
        _mm256_storeu_pd(ds.as_mut_ptr(), best_v);
        _mm_storeu_si128(idxs.as_mut_ptr() as *mut __m128i, best_idx_v);
        let mut best_d2 = f64::MAX;
        let mut best_idx = -1i32;
        for k in 0..4 {
            if idxs[k] >= 0 && ds[k] < best_d2 {
                best_d2 = ds[k];
                best_idx = idxs[k];
            }
        }
        while p < p_len {
            let dx = r.x - *px.get_unchecked(p);
            let dy = r.y - *py.get_unchecked(p);
            let dz = r.z - *pz.get_unchecked(p);
            let d2 = dx * dx + dy * dy + dz * dz;
            if d2 < best_d2 {
                best_d2 = d2;
                best_idx = p as i32;
            }
            p += 1;
        }
        cold.nearest_player_idx[i] = best_idx;
        cold.nearest_player_dist_sq[i] = if best_idx >= 0 { best_d2 as f32 } else { f32::MAX };
        if best_idx >= 0 {
            cold.dirty_flags[i] |= DIRTY_NEAREST_PLAYER;
        }
    }
}

// =========================================================================
// Phase 2: Zero-Copy Morton + f32 SIMD AABB + typeMask Spatial Query
// =========================================================================

#[allow(clippy::too_many_arguments)]
pub unsafe fn query_aabb(
    grid_ptr: *const u8,
    grid_cap: usize,
    q_min_x: f32,
    q_min_y: f32,
    q_min_z: f32,
    q_max_x: f32,
    q_max_y: f32,
    q_max_z: f32,
    req_mask: u32,
    exc_mask: u32,
    hits_ptr: *mut i32,
    hits_cap: usize,
) -> i32 {
    if grid_ptr.is_null() || hits_ptr.is_null() || grid_cap < GRID_HEADER_BYTES {
        return -1;
    }
    let header = std::slice::from_raw_parts(grid_ptr as *const u32, 16);
    if header[0] != GRID_MAGIC {
        return -1;
    }
    let normal_count = header[2] as usize;
    let large_count = header[3] as usize;
    let num_cells = header[4] as usize;
    let table_size = header[5] as usize;
    let cell_size = f32::from_bits(header[6]);
    let max_normal_half = f32::from_bits(header[7]);
    let move_pad = f32::from_bits(header[8]);
    let stride = header[9] as usize;

    if stride < 64 || !table_size.is_power_of_two() || grid_cap < grid_bytes(stride, table_size) {
        return -1;
    }
    if normal_count + large_count > stride {
        return -1;
    }
    if normal_count == 0 && large_count == 0 {
        return 0;
    }
    if !(q_min_x.is_finite() && q_min_y.is_finite() && q_min_z.is_finite()
        && q_max_x.is_finite() && q_max_y.is_finite() && q_max_z.is_finite())
    {
        return -1;
    }

    let grid = GridViews::from_raw(grid_ptr, stride, table_size);
    let q = [q_min_x, q_min_y, q_min_z, q_max_x, q_max_y, q_max_z];
    let mut written = 0usize;

    let expand = max_normal_half + move_pad;
    let inv_cell = 1.0f32 / cell_size;
    let min_cx = cell_coord_f32(q_min_x - expand, inv_cell);
    let max_cx = cell_coord_f32(q_max_x + expand, inv_cell);
    let min_cz = cell_coord_f32(q_min_z - expand, inv_cell);
    let max_cz = cell_coord_f32(q_max_z + expand, inv_cell);

    let span_x = (max_cx as i64) - (min_cx as i64) + 1;
    let span_z = (max_cz as i64) - (min_cz as i64) + 1;
    let cell_probes = span_x.saturating_mul(span_z);
    let use_hash = num_cells > 0
        && span_x > 0
        && span_z > 0
        && span_x <= LINEAR_SCAN_CELL_LIMIT
        && span_z <= LINEAR_SCAN_CELL_LIMIT
        && cell_probes <= LINEAR_SCAN_CELL_LIMIT
        && cell_probes.saturating_mul(6) < (normal_count as i64);

    if use_hash {
        #[cfg(target_arch = "x86_64")]
        {
            let level = simd::active();
            if level >= simd::LEVEL_AVX2 {
                return match query_hash_avx2(
                    &grid, table_size - 1, min_cx, max_cx, min_cz, max_cz,
                    normal_count, large_count, &q, req_mask, exc_mask, hits_ptr, hits_cap,
                ) {
                    Some(n) => n as i32,
                    None => -1,
                };
            }
            if level >= simd::LEVEL_SSE2 {
                return match query_hash_sse2(
                    &grid, table_size - 1, min_cx, max_cx, min_cz, max_cz,
                    normal_count, large_count, &q, req_mask, exc_mask, hits_ptr, hits_cap,
                ) {
                    Some(n) => n as i32,
                    None => -1,
                };
            }
        }
        let mask = table_size - 1;
        for cx in min_cx..=max_cx {
            for cz in min_cz..=max_cz {
                let mut slot = hash_cell(cx, cz, mask);
                loop {
                    let entry = *grid.hash_table.get_unchecked(slot);
                    if entry < 0 {
                        break;
                    }
                    let ci = entry as usize;
                    if *grid.cell_cx.get_unchecked(ci) == cx && *grid.cell_cz.get_unchecked(ci) == cz {
                        let start = *grid.cell_start.get_unchecked(ci) as usize;
                        let end = *grid.cell_end.get_unchecked(ci) as usize;
                        match filter_range_scalar(&grid, start, end, &q, req_mask, exc_mask, hits_ptr, written, hits_cap) {
                            Some(next) => written = next,
                            None => return -1,
                        }
                        break;
                    }
                    slot = (slot + 1) & mask;
                }
            }
        }
        if large_count > 0 {
            match filter_range_scalar(
                &grid,
                normal_count,
                normal_count + large_count,
                &q,
                req_mask,
                exc_mask,
                hits_ptr,
                written,
                hits_cap,
            ) {
                Some(next) => written = next,
                None => return -1,
            }
        }
    } else {
        match filter_range_dispatch(
            &grid,
            0,
            normal_count + large_count,
            &q,
            req_mask,
            exc_mask,
            hits_ptr,
            0,
            hits_cap,
        ) {
            Some(next) => written = next,
            None => return -1,
        }
    }

    written as i32
}

#[cfg(target_arch = "x86_64")]
#[target_feature(enable = "avx2")]
#[allow(clippy::too_many_arguments)]
unsafe fn query_hash_avx2(
    grid: &GridViews<'_>,
    mask: usize,
    min_cx: i32,
    max_cx: i32,
    min_cz: i32,
    max_cz: i32,
    normal_count: usize,
    large_count: usize,
    q: &[f32; 6],
    req_mask: u32,
    exc_mask: u32,
    hits: *mut i32,
    cap: usize,
) -> Option<usize> {
    use core::arch::x86_64::*;

    let min_x = grid.sorted_min_x.as_ptr();
    let min_y = grid.sorted_min_y.as_ptr();
    let min_z = grid.sorted_min_z.as_ptr();
    let max_x = grid.sorted_max_x.as_ptr();
    let max_y = grid.sorted_max_y.as_ptr();
    let max_z = grid.sorted_max_z.as_ptr();
    let tmask = grid.sorted_type_mask.as_ptr() as *const i32;
    let orig = grid.sorted_orig_id.as_ptr();
    let hash_table = grid.hash_table.as_ptr();
    let cell_cx = grid.cell_cx.as_ptr();
    let cell_cz = grid.cell_cz.as_ptr();
    let cell_start = grid.cell_start.as_ptr();
    let cell_end = grid.cell_end.as_ptr();

    let q_min_x = _mm256_set1_ps(q[0]);
    let q_min_y = _mm256_set1_ps(q[1]);
    let q_min_z = _mm256_set1_ps(q[2]);
    let q_max_x = _mm256_set1_ps(q[3]);
    let q_max_y = _mm256_set1_ps(q[4]);
    let q_max_z = _mm256_set1_ps(q[5]);
    let q0 = q[0];
    let q1 = q[1];
    let q2 = q[2];
    let q3 = q[3];
    let q4 = q[4];
    let q5 = q[5];

    let has_mask = (req_mask | exc_mask) != 0;
    let v_req = _mm256_set1_epi32(req_mask as i32);
    let v_exc = _mm256_set1_epi32(exc_mask as i32);
    let v_zero = _mm256_setzero_si256();

    let mut written = 0usize;

    macro_rules! scan_range_avx2 {
        ($start:expr, $end:expr) => {{
            let mut i = $start;
            let end = $end;
            while i + 8 <= end {
                let mut mask_bits = 0xFFi32;
                if has_mask {
                    let tm = _mm256_loadu_si256(tmask.add(i) as *const __m256i);
                    let ok_req = _mm256_cmpeq_epi32(_mm256_and_si256(tm, v_req), v_req);
                    let ok_exc = _mm256_cmpeq_epi32(_mm256_and_si256(tm, v_exc), v_zero);
                    mask_bits = _mm256_movemask_ps(_mm256_castsi256_ps(_mm256_and_si256(ok_req, ok_exc)));
                    if mask_bits == 0 {
                        i += 8;
                        continue;
                    }
                }
                let cx = _mm256_and_ps(
                    _mm256_cmp_ps::<_CMP_LT_OQ>(_mm256_loadu_ps(min_x.add(i)), q_max_x),
                    _mm256_cmp_ps::<_CMP_LT_OQ>(q_min_x, _mm256_loadu_ps(max_x.add(i))),
                );
                let cy = _mm256_and_ps(
                    _mm256_cmp_ps::<_CMP_LT_OQ>(_mm256_loadu_ps(min_y.add(i)), q_max_y),
                    _mm256_cmp_ps::<_CMP_LT_OQ>(q_min_y, _mm256_loadu_ps(max_y.add(i))),
                );
                let cz = _mm256_and_ps(
                    _mm256_cmp_ps::<_CMP_LT_OQ>(_mm256_loadu_ps(min_z.add(i)), q_max_z),
                    _mm256_cmp_ps::<_CMP_LT_OQ>(q_min_z, _mm256_loadu_ps(max_z.add(i))),
                );
                let mut bits = (_mm256_movemask_ps(_mm256_and_ps(cx, _mm256_and_ps(cy, cz))) & mask_bits) as u32;
                if bits != 0 {
                    let pop = bits.count_ones() as usize;
                    if written + pop > cap {
                        return None;
                    }
                    while bits != 0 {
                        let lane = bits.trailing_zeros() as usize;
                        *hits.add(written) = *orig.add(i + lane) as i32;
                        written += 1;
                        bits &= bits - 1;
                    }
                }
                i += 8;
            }
            while i < end {
                let tm = *(tmask.add(i) as *const u32);
                if (tm & req_mask) == req_mask
                    && (tm & exc_mask) == 0
                    && *min_x.add(i) < q3
                    && *max_x.add(i) > q0
                    && *min_y.add(i) < q4
                    && *max_y.add(i) > q1
                    && *min_z.add(i) < q5
                    && *max_z.add(i) > q2
                {
                    if written >= cap {
                        return None;
                    }
                    *hits.add(written) = *orig.add(i) as i32;
                    written += 1;
                }
                i += 1;
            }
        }};
    }

    for cx in min_cx..=max_cx {
        for cz in min_cz..=max_cz {
            let mut slot = hash_cell(cx, cz, mask);
            loop {
                let entry = *hash_table.add(slot);
                if entry < 0 {
                    break;
                }
                let ci = entry as usize;
                if *cell_cx.add(ci) == cx && *cell_cz.add(ci) == cz {
                    let s = *cell_start.add(ci) as usize;
                    let e = *cell_end.add(ci) as usize;
                    scan_range_avx2!(s, e);
                    break;
                }
                slot = (slot + 1) & mask;
            }
        }
    }
    if large_count > 0 {
        scan_range_avx2!(normal_count, normal_count + large_count);
    }
    Some(written)
}

#[cfg(target_arch = "x86_64")]
#[allow(clippy::too_many_arguments)]
unsafe fn query_hash_sse2(
    grid: &GridViews<'_>,
    mask: usize,
    min_cx: i32,
    max_cx: i32,
    min_cz: i32,
    max_cz: i32,
    normal_count: usize,
    large_count: usize,
    q: &[f32; 6],
    req_mask: u32,
    exc_mask: u32,
    hits: *mut i32,
    cap: usize,
) -> Option<usize> {
    let mut written = 0usize;
    for cx in min_cx..=max_cx {
        for cz in min_cz..=max_cz {
            let mut slot = hash_cell(cx, cz, mask);
            loop {
                let entry = *grid.hash_table.get_unchecked(slot);
                if entry < 0 {
                    break;
                }
                let ci = entry as usize;
                if *grid.cell_cx.get_unchecked(ci) == cx && *grid.cell_cz.get_unchecked(ci) == cz {
                    let s = *grid.cell_start.get_unchecked(ci) as usize;
                    let e = *grid.cell_end.get_unchecked(ci) as usize;
                    written = if e - s >= 4 {
                        filter_range_sse2(grid, s, e, q, req_mask, exc_mask, hits, written, cap)?
                    } else {
                        filter_range_scalar(grid, s, e, q, req_mask, exc_mask, hits, written, cap)?
                    };
                    break;
                }
                slot = (slot + 1) & mask;
            }
        }
    }
    if large_count > 0 {
        written = filter_range_sse2(grid, normal_count, normal_count + large_count, q, req_mask, exc_mask, hits, written, cap)?;
    }
    Some(written)
}

#[allow(clippy::too_many_arguments)]
#[inline]
unsafe fn filter_range_dispatch(
    grid: &GridViews<'_>,
    start: usize,
    end: usize,
    q: &[f32; 6],
    req_mask: u32,
    exc_mask: u32,
    hits: *mut i32,
    written: usize,
    cap: usize,
) -> Option<usize> {
    if start >= end {
        return Some(written);
    }
    #[cfg(target_arch = "x86_64")]
    {
        if end - start >= 8 && simd::active() >= simd::LEVEL_AVX2 {
            return filter_range_avx2(grid, start, end, q, req_mask, exc_mask, hits, written, cap);
        }
        if end - start >= 4 && simd::active() >= simd::LEVEL_SSE2 {
            return filter_range_sse2(grid, start, end, q, req_mask, exc_mask, hits, written, cap);
        }
    }
    filter_range_scalar(grid, start, end, q, req_mask, exc_mask, hits, written, cap)
}

#[cfg(target_arch = "x86_64")]
#[target_feature(enable = "avx2")]
#[allow(clippy::too_many_arguments)]
unsafe fn filter_range_avx2(
    grid: &GridViews<'_>,
    start: usize,
    end: usize,
    q: &[f32; 6],
    req_mask: u32,
    exc_mask: u32,
    hits: *mut i32,
    mut written: usize,
    cap: usize,
) -> Option<usize> {
    use core::arch::x86_64::*;

    let min_x = grid.sorted_min_x.as_ptr();
    let min_y = grid.sorted_min_y.as_ptr();
    let min_z = grid.sorted_min_z.as_ptr();
    let max_x = grid.sorted_max_x.as_ptr();
    let max_y = grid.sorted_max_y.as_ptr();
    let max_z = grid.sorted_max_z.as_ptr();
    let tmask = grid.sorted_type_mask.as_ptr() as *const i32;
    let orig = grid.sorted_orig_id.as_ptr();

    let q_min_x = _mm256_set1_ps(q[0]);
    let q_min_y = _mm256_set1_ps(q[1]);
    let q_min_z = _mm256_set1_ps(q[2]);
    let q_max_x = _mm256_set1_ps(q[3]);
    let q_max_y = _mm256_set1_ps(q[4]);
    let q_max_z = _mm256_set1_ps(q[5]);

    let has_mask = (req_mask | exc_mask) != 0;
    let v_req = _mm256_set1_epi32(req_mask as i32);
    let v_exc = _mm256_set1_epi32(exc_mask as i32);
    let v_zero = _mm256_setzero_si256();

    let mut i = start;
    while i + 8 <= end {
        let mut mask_bits = 0xFFi32;
        if has_mask {
            let tm = _mm256_loadu_si256(tmask.add(i) as *const __m256i);
            let ok_req = _mm256_cmpeq_epi32(_mm256_and_si256(tm, v_req), v_req);
            let ok_exc = _mm256_cmpeq_epi32(_mm256_and_si256(tm, v_exc), v_zero);
            let ok_m = _mm256_and_si256(ok_req, ok_exc);
            mask_bits = _mm256_movemask_ps(_mm256_castsi256_ps(ok_m));
            if mask_bits == 0 {
                i += 8;
                continue;
            }
        }

        let cx = _mm256_and_ps(
            _mm256_cmp_ps::<_CMP_LT_OQ>(_mm256_loadu_ps(min_x.add(i)), q_max_x),
            _mm256_cmp_ps::<_CMP_LT_OQ>(q_min_x, _mm256_loadu_ps(max_x.add(i))),
        );
        let cy = _mm256_and_ps(
            _mm256_cmp_ps::<_CMP_LT_OQ>(_mm256_loadu_ps(min_y.add(i)), q_max_y),
            _mm256_cmp_ps::<_CMP_LT_OQ>(q_min_y, _mm256_loadu_ps(max_y.add(i))),
        );
        let cz = _mm256_and_ps(
            _mm256_cmp_ps::<_CMP_LT_OQ>(_mm256_loadu_ps(min_z.add(i)), q_max_z),
            _mm256_cmp_ps::<_CMP_LT_OQ>(q_min_z, _mm256_loadu_ps(max_z.add(i))),
        );
        let mut bits = (_mm256_movemask_ps(_mm256_and_ps(cx, _mm256_and_ps(cy, cz))) & mask_bits) as u32;
        if bits != 0 {
            let pop = bits.count_ones() as usize;
            if written + pop > cap {
                return None;
            }
            while bits != 0 {
                let lane = bits.trailing_zeros() as usize;
                *hits.add(written) = *orig.add(i + lane) as i32;
                written += 1;
                bits &= bits - 1;
            }
        }
        i += 8;
    }

    filter_range_scalar(grid, i, end, q, req_mask, exc_mask, hits, written, cap)
}

#[cfg(target_arch = "x86_64")]
#[allow(clippy::too_many_arguments)]
unsafe fn filter_range_sse2(
    grid: &GridViews<'_>,
    start: usize,
    end: usize,
    q: &[f32; 6],
    req_mask: u32,
    exc_mask: u32,
    hits: *mut i32,
    mut written: usize,
    cap: usize,
) -> Option<usize> {
    use core::arch::x86_64::*;

    let min_x = grid.sorted_min_x.as_ptr();
    let min_y = grid.sorted_min_y.as_ptr();
    let min_z = grid.sorted_min_z.as_ptr();
    let max_x = grid.sorted_max_x.as_ptr();
    let max_y = grid.sorted_max_y.as_ptr();
    let max_z = grid.sorted_max_z.as_ptr();
    let tmask = grid.sorted_type_mask.as_ptr() as *const i32;
    let orig = grid.sorted_orig_id.as_ptr();

    let q_min_x = _mm_set1_ps(q[0]);
    let q_min_y = _mm_set1_ps(q[1]);
    let q_min_z = _mm_set1_ps(q[2]);
    let q_max_x = _mm_set1_ps(q[3]);
    let q_max_y = _mm_set1_ps(q[4]);
    let q_max_z = _mm_set1_ps(q[5]);

    let has_mask = (req_mask | exc_mask) != 0;
    let v_req = _mm_set1_epi32(req_mask as i32);
    let v_exc = _mm_set1_epi32(exc_mask as i32);
    let v_zero = _mm_setzero_si128();

    let mut i = start;
    while i + 4 <= end {
        let mut mask_bits = 0xFi32;
        if has_mask {
            let tm = _mm_loadu_si128(tmask.add(i) as *const __m128i);
            let ok_req = _mm_cmpeq_epi32(_mm_and_si128(tm, v_req), v_req);
            let ok_exc = _mm_cmpeq_epi32(_mm_and_si128(tm, v_exc), v_zero);
            let ok_m = _mm_and_si128(ok_req, ok_exc);
            mask_bits = _mm_movemask_ps(_mm_castsi128_ps(ok_m));
            if mask_bits == 0 {
                i += 4;
                continue;
            }
        }

        let cx = _mm_and_ps(
            _mm_cmplt_ps(_mm_loadu_ps(min_x.add(i)), q_max_x),
            _mm_cmplt_ps(q_min_x, _mm_loadu_ps(max_x.add(i))),
        );
        let cy = _mm_and_ps(
            _mm_cmplt_ps(_mm_loadu_ps(min_y.add(i)), q_max_y),
            _mm_cmplt_ps(q_min_y, _mm_loadu_ps(max_y.add(i))),
        );
        let cz = _mm_and_ps(
            _mm_cmplt_ps(_mm_loadu_ps(min_z.add(i)), q_max_z),
            _mm_cmplt_ps(q_min_z, _mm_loadu_ps(max_z.add(i))),
        );
        let mut bits = (_mm_movemask_ps(_mm_and_ps(cx, _mm_and_ps(cy, cz))) & mask_bits) as u32;
        if bits != 0 {
            let pop = bits.count_ones() as usize;
            if written + pop > cap {
                return None;
            }
            while bits != 0 {
                let lane = bits.trailing_zeros() as usize;
                *hits.add(written) = *orig.add(i + lane) as i32;
                written += 1;
                bits &= bits - 1;
            }
        }
        i += 4;
    }

    filter_range_scalar(grid, i, end, q, req_mask, exc_mask, hits, written, cap)
}

#[allow(clippy::too_many_arguments)]
#[inline(always)]
unsafe fn filter_range_scalar(
    grid: &GridViews<'_>,
    start: usize,
    end: usize,
    q: &[f32; 6],
    req_mask: u32,
    exc_mask: u32,
    hits: *mut i32,
    mut written: usize,
    cap: usize,
) -> Option<usize> {
    let min_x = grid.sorted_min_x.as_ptr();
    let min_y = grid.sorted_min_y.as_ptr();
    let min_z = grid.sorted_min_z.as_ptr();
    let max_x = grid.sorted_max_x.as_ptr();
    let max_y = grid.sorted_max_y.as_ptr();
    let max_z = grid.sorted_max_z.as_ptr();
    let tmask = grid.sorted_type_mask.as_ptr();
    let orig = grid.sorted_orig_id.as_ptr();

    let mut i = start;
    while i < end {
        let tm = *tmask.add(i);
        if (tm & req_mask) == req_mask
            && (tm & exc_mask) == 0
            && *min_x.add(i) < q[3]
            && *max_x.add(i) > q[0]
            && *min_y.add(i) < q[4]
            && *max_y.add(i) > q[1]
            && *min_z.add(i) < q[5]
            && *max_z.add(i) > q[2]
        {
            if written >= cap {
                return None;
            }
            *hits.add(written) = *orig.add(i) as i32;
            written += 1;
        }
        i += 1;
    }
    Some(written)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{cramming_scalar, STRIDE_IN, STRIDE_OUT};

    struct AlignedBuf {
        raw: Vec<u8>,
        offset: usize,
        len: usize,
    }

    impl AlignedBuf {
        fn new(len: usize) -> Self {
            let raw = vec![0u8; len + 64];
            let addr = raw.as_ptr() as usize;
            let aligned = (addr + 63) & !63;
            let offset = aligned - addr;
            Self { raw, offset, len }
        }
        fn as_ptr(&self) -> *const u8 {
            unsafe { self.raw.as_ptr().add(self.offset) }
        }
        fn as_mut_ptr(&mut self) -> *mut u8 {
            unsafe { self.raw.as_mut_ptr().add(self.offset) }
        }
    }

    #[test]
    fn hot_record_layout_exact() {
        assert_eq!(std::mem::size_of::<HotRecord>(), HOT_RECORD_BYTES);
        assert_eq!(std::mem::align_of::<HotRecord>(), 8);
    }

    #[test]
    fn morton_preserves_locality_across_zero() {
        let m00 = morton2d(0, 0);
        let m10 = morton2d(1, 0);
        let m01 = morton2d(0, 1);
        let m11 = morton2d(1, 1);
        assert!(m00 < m10 && m10 < m01 && m01 < m11);
        assert_ne!(morton2d(-1, -1), morton2d(0, 0));
    }

    #[test]
    fn soa_cramming_matches_reference_exact() {
        let _g = crate::simd::test_lock();
        let n = 150usize;
        let stride = 256usize;
        let table_size = 1024usize;
        let max_players = 64usize;

        let mut hot = AlignedBuf::new(hot_bytes(stride));
        let mut cold = AlignedBuf::new(cold_bytes(stride));
        let mut grid = AlignedBuf::new(grid_bytes(stride, table_size));
        let mut players = AlignedBuf::new(players_bytes(max_players));

        let mut ref_in = vec![0.0f64; n * STRIDE_IN];
        let mut ref_out = vec![0.0f64; n * STRIDE_OUT];

        let mut rng: u64 = 0x1234_5678_9ABC_DEF0;
        let mut next_f = || -> f64 {
            rng ^= rng << 13;
            rng ^= rng >> 7;
            rng ^= rng << 17;
            ((rng >> 11) as f64) / ((1u64 << 53) as f64)
        };

        unsafe {
            let recs = std::slice::from_raw_parts_mut(hot.as_mut_ptr() as *mut HotRecord, stride);
            for i in 0..n {
                let px = (next_f() - 0.5) * 4.0;
                let pz = (next_f() - 0.5) * 4.0;
                let py = 64.0 + (next_f() - 0.5) * 0.5;
                let half = 0.3 + next_f() * 0.25;
                let height = 1.95;

                recs[i] = HotRecord {
                    x: px,
                    y: py,
                    z: pz,
                    half_w: half,
                    box_min_y: py,
                    box_max_y: py + height,
                    min_x: (px - half) as f32,
                    max_x: (px + half) as f32,
                    min_z: (pz - half) as f32,
                    max_z: (pz + half) as f32,
                    flags: FLAG_ALIVE | FLAG_PUSHABLE | FLAG_IS_MOB | FLAG_ON_GROUND | (TIER_0 << TIER_SHIFT),
                    type_mask: if i % 3 == 0 { 0b101 } else { 0b011 },
                    root_id: (i + 1) as i32,
                    _pad: 0,
                };

                let b = i * STRIDE_IN;
                ref_in[b] = (i + 1) as f64;
                ref_in[b + 1] = 1.0;
                ref_in[b + 2] = px;
                ref_in[b + 3] = pz;
                ref_in[b + 4] = half;
                ref_in[b + 5] = py;
                ref_in[b + 6] = py + height;
                ref_in[b + 7] = (i + 1) as f64;
            }

            let px_s = std::slice::from_raw_parts_mut(players.as_mut_ptr() as *mut f64, max_players);
            let py_s = std::slice::from_raw_parts_mut(players.as_mut_ptr().add(max_players * 8) as *mut f64, max_players);
            let pz_s = std::slice::from_raw_parts_mut(players.as_mut_ptr().add(max_players * 16) as *mut f64, max_players);
            px_s[0] = 10.0; py_s[0] = 64.0; pz_s[0] = 10.0;
            px_s[1] = -2.0; py_s[1] = 64.0; pz_s[1] = 1.0;
            px_s[2] = 50.0; py_s[2] = 64.0; pz_s[2] = -50.0;
            px_s[3] = 80.0; py_s[3] = 64.0; pz_s[3] = 80.0;
            px_s[4] = -90.0; py_s[4] = 64.0; pz_s[4] = -90.0;

            cramming_scalar(&ref_in, &mut ref_out, n);

            for level in 0..=crate::simd::detect() {
                crate::simd::select(level);
                let rc = tick_batch(
                    hot.as_ptr(), hot.len,
                    cold.as_mut_ptr(), cold.len,
                    grid.as_mut_ptr(), grid.len,
                    players.as_ptr(), players.len,
                    n, 5, stride, table_size, max_players,
                    2.0, 0.35, 1024.0,
                    BATCH_DO_CRAM | BATCH_DO_NEAREST | BATCH_DO_SLEEP,
                );
                assert_eq!(rc, 0, "tick_batch failed at level {level}");

                let cv = ColdViewsMut::from_raw(cold.as_mut_ptr(), stride);
                for i in 0..n {
                    let rx = (ref_out[i * STRIDE_OUT + 1] * VANILLA_PAIR_FACTOR) as f32;
                    let rz = (ref_out[i * STRIDE_OUT + 2] * VANILLA_PAIR_FACTOR) as f32;
                    let rc_cram = ref_out[i * STRIDE_OUT + 3] as i32;
                    let sx = if (cv.dirty_flags[i] & DIRTY_PUSH) != 0 { cv.push_out_x[i] } else { 0.0 };
                    let sz = if (cv.dirty_flags[i] & DIRTY_PUSH) != 0 { cv.push_out_z[i] } else { 0.0 };
                    let sc = if (cv.dirty_flags[i] & DIRTY_CRAM) != 0 { cv.cramming_count[i] } else { 0 };
                    assert!((sx - rx).abs() < 1e-5, "level={level} i={i} pushX");
                    assert!((sz - rz).abs() < 1e-5, "level={level} i={i} pushZ");
                    assert_eq!(sc, rc_cram, "level={level} i={i} cram");
                    assert_eq!(cv.nearest_player_idx[i], 1, "level={level} i={i} nearestPlayer");
                }

                let pad = 0.35f32 + 1.0e-3f32;
                let mut hits = vec![0i32; stride];
                let q = [-1.0f32, 63.0, -1.0, 1.0, 67.0, 1.0];
                let found = query_aabb(
                    grid.as_ptr(), grid.len,
                    q[0], q[1], q[2], q[3], q[4], q[5],
                    0b100, 0b010,
                    hits.as_mut_ptr(), hits.len(),
                );
                assert!(found >= 0);
                let mut got: Vec<i32> = hits[..found as usize].to_vec();
                got.sort_unstable();
                let mut expected: Vec<i32> = (0..n)
                    .filter(|&i| {
                        let r = &recs[i];
                        (i % 3 == 0)
                            && (r.min_x - pad) < q[3]
                            && (r.max_x + pad) > q[0]
                            && (r.box_min_y as f32 - pad) < q[4]
                            && (r.box_max_y as f32 + pad) > q[1]
                            && (r.min_z - pad) < q[5]
                            && (r.max_z + pad) > q[2]
                    })
                    .map(|i| i as i32)
                    .collect();
                expected.sort_unstable();
                assert_eq!(got, expected, "level={level} query_aabb mismatch");
            }
        }
    }

    #[test]
    fn soa_tier2_overlap_sleep_and_dynamic_resize() {
        let _g = crate::simd::test_lock();
        let stride = 64usize;
        let table_size = 256usize;
        let max_players = 64usize;

        let mut hot = AlignedBuf::new(hot_bytes(stride));
        let mut cold = AlignedBuf::new(cold_bytes(stride));
        let mut grid = AlignedBuf::new(grid_bytes(stride, table_size));
        let mut players = AlignedBuf::new(players_bytes(max_players));

        unsafe {
            let recs = std::slice::from_raw_parts_mut(hot.as_mut_ptr() as *mut HotRecord, stride);
            let coords = [(0.0, 64.0, 0.0), (0.1, 64.0, 0.0), (100.0, 64.0, 100.0), (200.0, 64.0, 200.0)];
            let fl = [
                FLAG_ALIVE | FLAG_PUSHABLE | FLAG_IS_MOB | FLAG_ON_GROUND | (TIER_0 << TIER_SHIFT),
                FLAG_ALIVE | FLAG_PUSHABLE | (TIER_2 << TIER_SHIFT),
                FLAG_ALIVE | FLAG_PUSHABLE | FLAG_IS_MOB | FLAG_ON_GROUND | (TIER_0 << TIER_SHIFT),
                FLAG_ALIVE | FLAG_PUSHABLE | FLAG_IS_MOB | FLAG_ON_GROUND | (TIER_1 << TIER_SHIFT),
            ];
            for i in 0..4 {
                let (px, py, pz) = coords[i];
                recs[i] = HotRecord {
                    x: px, y: py, z: pz,
                    half_w: 0.3, box_min_y: py, box_max_y: py + 1.8,
                    min_x: (px - 0.3) as f32, max_x: (px + 0.3) as f32,
                    min_z: (pz - 0.3) as f32, max_z: (pz + 0.3) as f32,
                    flags: fl[i], type_mask: 1, root_id: (i + 1) as i32, _pad: 0,
                };
            }

            let px_s = std::slice::from_raw_parts_mut(players.as_mut_ptr() as *mut f64, max_players);
            let py_s = std::slice::from_raw_parts_mut(players.as_mut_ptr().add(max_players * 8) as *mut f64, max_players);
            let pz_s = std::slice::from_raw_parts_mut(players.as_mut_ptr().add(max_players * 16) as *mut f64, max_players);
            px_s[0] = 0.0; py_s[0] = 64.0; pz_s[0] = 0.0;

            let rc = tick_batch(
                hot.as_ptr(), hot.len,
                cold.as_mut_ptr(), cold.len,
                grid.as_mut_ptr(), grid.len,
                players.as_ptr(), players.len,
                4, 1, stride, table_size, max_players,
                2.0, 0.35, 1024.0,
                BATCH_DO_CRAM | BATCH_DO_NEAREST | BATCH_DO_SLEEP,
            );
            assert_eq!(rc, 0);
            let cv = ColdViewsMut::from_raw(cold.as_mut_ptr(), stride);
            assert_ne!(cv.dirty_flags[0] & DIRTY_FALLBACK_PUSH, 0);
            assert_eq!(cv.dirty_flags[0] & DIRTY_IDLE_SLEEP, 0);
            assert_ne!(cv.dirty_flags[2] & DIRTY_IDLE_SLEEP, 0);
            assert_eq!(cv.dirty_flags[3] & DIRTY_IDLE_SLEEP, 0);

            // Resize regression test on same thread
            let stride2 = 128usize;
            let table2 = 1024usize;
            let mut hot2 = AlignedBuf::new(hot_bytes(stride2));
            let mut cold2 = AlignedBuf::new(cold_bytes(stride2));
            let mut grid2 = AlignedBuf::new(grid_bytes(stride2, table2));
            let recs2 = std::slice::from_raw_parts_mut(hot2.as_mut_ptr() as *mut HotRecord, stride2);
            recs2[0] = HotRecord {
                x: 0.0, y: 64.0, z: 0.0,
                half_w: 0.3, box_min_y: 64.0, box_max_y: 65.8,
                min_x: -0.3, max_x: 0.3, min_z: -0.3, max_z: 0.3,
                flags: FLAG_ALIVE | FLAG_PUSHABLE | FLAG_IS_MOB | FLAG_ON_GROUND | (TIER_0 << TIER_SHIFT),
                type_mask: 1, root_id: 1, _pad: 0,
            };
            let rc2 = tick_batch(
                hot2.as_ptr(), hot2.len,
                cold2.as_mut_ptr(), cold2.len,
                grid2.as_mut_ptr(), grid2.len,
                players.as_ptr(), players.len,
                1, 0, stride2, table2, max_players,
                2.0, 0.35, 1024.0,
                BATCH_DO_CRAM | BATCH_DO_NEAREST | BATCH_DO_SLEEP | BATCH_SLEEP_NO_PLAYERS,
            );
            assert_eq!(rc2, 0);
            let cv2 = ColdViewsMut::from_raw(cold2.as_mut_ptr(), stride2);
            assert_ne!(cv2.dirty_flags[0] & DIRTY_IDLE_SLEEP, 0, "BATCH_SLEEP_NO_PLAYERS should sleep isolated stationary mob");
        }
    }

    #[test]
    fn soa_mixed_tier0_and_tier2_partition_matches_scalar_all_simd() {
        let _g = crate::simd::test_lock();
        let n = 48usize;
        let stride = 128usize;
        let table_size = 512usize;
        let max_players = 64usize;

        let mut hot = AlignedBuf::new(hot_bytes(stride));
        let mut cold_ref = AlignedBuf::new(cold_bytes(stride));
        let mut grid_ref = AlignedBuf::new(grid_bytes(stride, table_size));
        let mut cold_cur = AlignedBuf::new(cold_bytes(stride));
        let mut grid_cur = AlignedBuf::new(grid_bytes(stride, table_size));
        let players = AlignedBuf::new(players_bytes(max_players));

        unsafe {
            let recs = std::slice::from_raw_parts_mut(hot.as_mut_ptr() as *mut HotRecord, stride);
            let mut rng: u64 = 0xCAFE_BABE_1337_0001;
            let mut next_f = || -> f64 {
                rng ^= rng << 13;
                rng ^= rng >> 7;
                rng ^= rng << 17;
                ((rng >> 11) as f64) / ((1u64 << 53) as f64)
            };
            for i in 0..n {
                let px = (next_f() - 0.5) * 3.0;
                let pz = (next_f() - 0.5) * 3.0;
                let py = 64.0;
                let tier = if i % 7 == 0 { TIER_2 } else { TIER_0 };
                recs[i] = HotRecord {
                    x: px, y: py, z: pz,
                    half_w: 0.35, box_min_y: py, box_max_y: py + 1.8,
                    min_x: (px - 0.35) as f32, max_x: (px + 0.35) as f32,
                    min_z: (pz - 0.35) as f32, max_z: (pz + 0.35) as f32,
                    flags: FLAG_ALIVE | FLAG_PUSHABLE | FLAG_IS_MOB | FLAG_ON_GROUND | (tier << TIER_SHIFT),
                    type_mask: 1, root_id: (i + 1) as i32, _pad: 0,
                };
            }

            crate::simd::select(0);
            assert_eq!(
                tick_batch(
                    hot.as_ptr(), hot.len, cold_ref.as_mut_ptr(), cold_ref.len,
                    grid_ref.as_mut_ptr(), grid_ref.len, players.as_ptr(), players.len,
                    n, 0, stride, table_size, max_players, 2.0, 0.55, 1024.0, BATCH_DO_CRAM
                ),
                0
            );
            let cv_ref = ColdViewsMut::from_raw(cold_ref.as_mut_ptr(), stride);

            for level in 1..=crate::simd::detect() {
                crate::simd::select(level);
                assert_eq!(
                    tick_batch(
                        hot.as_ptr(), hot.len, cold_cur.as_mut_ptr(), cold_cur.len,
                        grid_cur.as_mut_ptr(), grid_cur.len, players.as_ptr(), players.len,
                        n, 0, stride, table_size, max_players, 2.0, 0.55, 1024.0, BATCH_DO_CRAM
                    ),
                    0
                );
                let cv = ColdViewsMut::from_raw(cold_cur.as_mut_ptr(), stride);
                for i in 0..n {
                    assert_eq!(cv.dirty_flags[i], cv_ref.dirty_flags[i], "level={level} i={i} dirty");
                    assert_eq!(cv.neighbor_count[i], cv_ref.neighbor_count[i], "level={level} i={i} neigh");
                    if (cv.dirty_flags[i] & DIRTY_FALLBACK_PUSH) == 0 && (cv.dirty_flags[i] & DIRTY_PUSH) != 0 {
                        assert!((cv.push_out_x[i] - cv_ref.push_out_x[i]).abs() < 1e-5, "level={level} i={i} px");
                        assert!((cv.push_out_z[i] - cv_ref.push_out_z[i]).abs() < 1e-5, "level={level} i={i} pz");
                    }
                    if (cv.dirty_flags[i] & DIRTY_FALLBACK_PUSH) == 0 && (cv.dirty_flags[i] & DIRTY_CRAM) != 0 {
                        assert_eq!(cv.cramming_count[i], cv_ref.cramming_count[i], "level={level} i={i} cram");
                    }
                }
            }
        }
    }
}
