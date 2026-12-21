//! Compare compression levels on the same length-prefixed groups from bench/network/load.py.
use libdeflater::{CompressionLvl, Compressor};
use mcproto_codec::varint::VarIntRead;
use std::{env, fs, hint::black_box, time::Instant};

fn measure(codec: &str, level: i32, mut run: impl FnMut() -> usize) {
    let bytes = run();
    let mut times = [0.0; 7];
    for t in &mut times {
        let start = Instant::now();
        assert_eq!(black_box(run()), bytes);
        *t = start.elapsed().as_secs_f64() * 1_000.0;
    }
    times.sort_by(f64::total_cmp);
    println!("{codec},{level},{bytes},{:.3}", times[3]);
}

fn main() {
    let data = fs::read(env::args().nth(1).expect("provide a *-chunks.bin capture")).unwrap();
    let mut groups = Vec::new();
    let mut packets = Vec::new();
    let mut rest = data.as_slice();
    while !rest.is_empty() {
        let (size, tail) = rest.split_at(4);
        let n = u32::from_be_bytes(size.try_into().unwrap()) as usize;
        assert!((1..=524288).contains(&n));
        let (mut group, tail) = tail.split_at(n);
        groups.push(group);
        rest = tail;
        while !group.is_empty() {
            let n = group.read_varint().unwrap();
            assert!(n > 0);
            let (packet, tail) = group.split_at(n as usize);
            packets.push(packet);
            group = tail;
        }
    }
    assert!(!groups.is_empty());
    eprintln!(
        "{} groups, {} packets, {} bytes",
        groups.len(),
        packets.len(),
        data.len()
    );
    // Compressed bodies only. Network envelopes are included in the server measurements.
    println!("codec,level,compressed_bytes,wall_ms");
    let mut dst = vec![0; 600000];
    for level in [1, 2, 3, 4, 5, 6, 8, 10] {
        let mut ctx = zstd::bulk::Compressor::new(level).unwrap();
        measure("zstd", level, || {
            groups
                .iter()
                .map(|src| ctx.compress_to_buffer(src, &mut dst[..]).unwrap())
                .sum()
        });
    }
    for level in [1, 2, 3, 4, 5, 6, 7, 8, 9] {
        let mut ctx = Compressor::new(CompressionLvl::new(level).unwrap());
        measure("zlib", level, || {
            packets
                .iter()
                .map(|src| ctx.zlib_compress(src, &mut dst).unwrap())
                .sum()
        });
    }
}
