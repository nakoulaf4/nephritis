//! Lossless short entity records. Java has already classified outbound packet
//! classes. For protocol 775 we also check the on-wire opcode with ghast.
use super::batch::MAX_PACKETS;
use ghast_entity::v26_1::Tracker;
use mcproto_codec::varint::VarIntRead;

const STRIDE: usize = 32;
pub const CAPACITY: usize = MAX_PACKETS * STRIDE;
const MIN_ROWS: usize = 16;

thread_local! {
    static TRACKER: Tracker = Tracker::new(Default::default());
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Mode {
    Plain,
    Classified,
    Protocol775,
}

// The first column is an array of one-byte packet sizes. Each subsequent
// column omits rows that are too short. Prefix sums locate the columns without
// padding, extra bytes on the wire or a per-packet object.
fn offsets(lengths: &[u8], total: usize) -> Option<[usize; STRIDE]> {
    if !(MIN_ROWS..=MAX_PACKETS).contains(&lengths.len()) {
        return None;
    }
    let mut positions = [0; STRIDE];
    for &len in lengths {
        if !(2..STRIDE as u8).contains(&len) {
            return None;
        }
        positions[len as usize] += 1;
    }
    let mut height = lengths.len();
    let mut cursor = 0;
    for pos in &mut positions {
        let finished = *pos;
        *pos = cursor;
        cursor += height;
        height -= finished;
    }
    (cursor == total).then_some(positions)
}

pub fn encode(src: &[u8], dst: &mut [u8], mode: Mode) -> Option<()> {
    if mode == Mode::Plain || src.len() > CAPACITY || src.len() != dst.len() {
        return None;
    }
    let mut count = 0;
    let mut rows = src;
    while let Some((&len, rest)) = rows.split_first() {
        if !(2..STRIDE as u8).contains(&len) || count == MAX_PACKETS {
            return None;
        }
        let (mut body, next) = rest.split_at_checked(len as usize)?;
        if mode == Mode::Protocol775 {
            let id = body.read_varint().ok()?;
            if !TRACKER.with(|tracker| tracker.wants(id)) {
                return None;
            }
        }
        dst[count] = len;
        count += 1;
        rows = next;
    }
    let mut pos = offsets(&dst[..count], src.len())?;
    let mut remaining = src;
    let mut previous = 0u8;
    while let Some((&len, rest)) = remaining.split_first() {
        let (body, next) = rest.split_at(len as usize);
        for (p, &byte) in pos[1..].iter_mut().zip(body) {
            dst[*p] = byte;
            *p += 1;
        }
        // The first byte after the common one-byte opcode is usually an
        // entity ID. Delta coding is reversible for any value in this column.
        dst[pos[2] - 1] = body[1].wrapping_sub(previous);
        previous = body[1];
        remaining = next;
    }
    Some(())
}

pub fn decode(src: &[u8], dst: &mut [u8], count: usize) -> Option<()> {
    if src.len() != dst.len() {
        return None;
    }
    let lengths = src.get(..count)?;
    let mut pos = offsets(lengths, dst.len())?;
    let mut remaining = dst;
    let mut previous = 0u8;
    for &len in lengths {
        let (row, next) = remaining.split_at_mut(1 + len as usize);
        row[0] = len;
        for (p, byte) in pos[1..].iter_mut().zip(&mut row[1..]) {
            *byte = src[*p];
            *p += 1;
        }
        row[2] = row[2].wrapping_add(previous);
        previous = row[2];
        remaining = next;
    }
    Some(())
}
