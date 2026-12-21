use crate::columns::{self, Mode};
use mcproto_codec::varint::VarIntRead;
use std::cell::RefCell;
use zstd::{bulk, zstd_safe};

pub const MAX_PACKETS: usize = 128;
const MAX_BYTES: usize = 512 * 1024;

thread_local! {
    // Per event loop, not per connection. No compression history is shared between frames.
    static ENCODER: RefCell<Option<bulk::Compressor<'static>>> = RefCell::new(bulk::Compressor::new(1).ok());
    static LARGE_ENCODER: RefCell<Option<bulk::Compressor<'static>>> = RefCell::new(bulk::Compressor::new(6).ok());
    static DECODER: RefCell<Option<bulk::Decompressor<'static>>> = RefCell::new(bulk::Decompressor::new().ok());
}

pub fn pack(src: &[u8], dst: &mut [u8], lz4: bool, mode: Mode) -> Option<usize> {
    if src.is_empty() || src.len() > MAX_BYTES {
        return None;
    }
    let (layout, compressed) = dst.split_first_mut()?;
    *layout = 0;
    let mut scratch = [0; columns::CAPACITY];
    let input = if mode != Mode::Plain
        && src.len() <= scratch.len()
        && columns::encode(src, &mut scratch[..src.len()], mode).is_some()
    {
        *layout = 1;
        &scratch[..src.len()]
    } else {
        src
    };
    let written = if lz4 {
        lz4_flex::block::compress_into(input, compressed).ok()?
    } else {
        let encoder = if input.len() >= 8192 {
            &LARGE_ENCODER
        } else {
            &ENCODER
        };
        encoder.with(|c| {
            c.borrow_mut()
                .as_mut()?
                .compress_to_buffer(input, compressed)
                .ok()
        })?
    };
    Some(1 + written)
}

pub fn unpack(src: &[u8], dst: &mut [u8], index: &mut [u8], lz4: bool) -> Option<usize> {
    if src.len() > MAX_BYTES
        || dst.is_empty()
        || dst.len() > MAX_BYTES
        || !index.len().is_multiple_of(8)
    {
        return None;
    }
    let count = index.len() / 8;
    if !(1..=MAX_PACKETS).contains(&count) {
        return None;
    }
    let (&layout, compressed) = src.split_first()?;
    let mut scratch = [0; columns::CAPACITY];
    let data = match layout {
        0 => &mut *dst,
        1 => scratch.get_mut(..dst.len())?,
        _ => return None,
    };
    let written = if lz4 {
        lz4_flex::block::decompress_into(compressed, data).ok()?
    } else {
        // Do not accept concatenated frames, unknown sizes or trailing bytes.
        if zstd_safe::get_frame_content_size(compressed).ok()?? != data.len() as u64
            || zstd_safe::find_frame_compressed_size(compressed).ok()? != compressed.len()
        {
            return None;
        }
        DECODER.with(|d| {
            d.borrow_mut()
                .as_mut()?
                .decompress_to_buffer(compressed, data)
                .ok()
        })?
    };
    if written != dst.len() {
        return None;
    }
    if layout == 1 {
        columns::decode(&scratch[..written], dst, count)?;
    }
    // Validate the entire frame before Java dispatches even its first packet.
    // Two contiguous arrays of big-endian 32-bit offsets and sizes.
    let (offsets, lengths) = index.split_at_mut(count * 4);
    let mut rest = &dst[..];
    for (offset, length) in offsets
        .as_chunks_mut::<4>()
        .0
        .iter_mut()
        .zip(lengths.as_chunks_mut::<4>().0.iter_mut())
    {
        let (len, bytes) = rest.read_varint_with_size().ok()?;
        if len <= 0
            || len as usize > rest.len()
            || bytes > 3
            || (bytes > 1 && len < (1 << (7 * (bytes - 1))))
        {
            return None;
        }
        offset.copy_from_slice(&((written - rest.len()) as u32).to_be_bytes());
        length.copy_from_slice(&len.to_be_bytes());
        rest = &rest[len as usize..];
    }
    rest.is_empty().then_some(written)
}
