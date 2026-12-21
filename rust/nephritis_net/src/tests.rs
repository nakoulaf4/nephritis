use super::*;
use mcproto_codec::varint::VarIntWrite;

fn sample(count: usize) -> Vec<u8> {
    let mut src = Vec::new();
    for n in 0..count {
        let len = n * 31 + 1;
        src.write_varint(len as i32).unwrap();
        src.extend((0..len).map(|i| (i * 19 + n) as u8));
    }
    src
}

#[test]
fn batch_roundtrip_and_index() {
    for count in [1, 2, 32, 128] {
        let src = sample(count);
        for (enc, dec) in [(ZSTD, UNZSTD), (LZ4, UNLZ4)] {
            let mut output = vec![0; src.len() * 2 + 128];
            let size = process(enc, &src, &mut output, &mut []).unwrap();
            let mut data = vec![0; src.len()];
            let mut index = vec![0; count * 8];
            assert_eq!(
                process(dec, &output[..size], &mut data, &mut index),
                Some(src.len())
            );
            assert_eq!(src, data);
            for n in 0..count {
                let get =
                    |i| u32::from_be_bytes(index[i * 4..i * 4 + 4].try_into().unwrap()) as usize;
                assert_eq!(get(n + count), n * 31 + 1);
                assert_eq!(data[get(n)], n as u8);
            }
            assert_eq!(
                process(dec, &output[..size - 1], &mut data, &mut index),
                None
            );
            assert_eq!(
                process(dec, &output[..size], &mut data, &mut index[8..]),
                None
            );
        }
    }
}

#[test]
fn entity_columns_are_lossless() {
    let tracker = ghast_entity::v26_1::Tracker::new(Default::default());
    let id = tracker.packet_ids().find(|x| (0..128).contains(x)).unwrap() as u8;
    let mut src = vec![0; 128 * 12];
    for (i, row) in src.as_chunks_mut::<12>().0.iter_mut().enumerate() {
        row[0] = 11;
        row[1] = id;
        row[2] = i as u8;
    }
    for (enc, dec) in [(ENTITY_ZSTD, UNZSTD), (ENTITY_LZ4, UNLZ4)] {
        let mut output = vec![0; 4096];
        let size = process(enc, &src, &mut output, &mut []).unwrap();
        assert_eq!(output[0], 1);
        let mut data = vec![0; src.len()];
        assert_eq!(
            process(dec, &output[..size], &mut data, &mut [0; 1024]),
            Some(src.len())
        );
        assert_eq!(src, data);
        output[0] = 255;
        assert_eq!(
            process(dec, &output[..size], &mut data, &mut [0; 1024]),
            None
        );
    }
}

#[test]
fn mixed_entity_columns_round_trip_and_reject_invalid_lengths() {
    let mut random: u32 = 77;
    for count in 16..=128 {
        let mut src = Vec::new();
        for i in 0..count {
            let len = 2 + (i * 17 % 30);
            src.push(len as u8);
            for _ in 0..len {
                random = random.wrapping_mul(1664525).wrapping_add(1013904223);
                src.push((random >> 24) as u8);
            }
        }
        let mut table = vec![0; src.len()];
        let mut restored = vec![0; src.len()];
        columns::encode(&src, &mut table, columns::Mode::Classified).unwrap();
        columns::decode(&table, &mut restored, count).unwrap();
        assert_eq!(src, restored);
        for bad in [0, 1, 3, 32, 255] {
            table[0] = bad;
            assert!(columns::decode(&table, &mut restored, count).is_none());
        }
    }
}

#[test]
fn columns_leave_unclassified_or_long_rows_alone() {
    let tracker = ghast_entity::v26_1::Tracker::new(Default::default());
    let other = (0..128).find(|&id| !tracker.wants(id)).unwrap() as u8;
    for rows in [
        [2, other, 5].repeat(32),
        vec![32; 33 * 16],
        [1, 2].repeat(96),
    ] {
        let mut output = vec![0; 8192];
        let mut decoded = vec![0; rows.len()];
        let size = process(ENTITY_ZSTD, &rows, &mut output, &mut []).unwrap();
        assert_eq!(output[0], 0);
        assert_eq!(
            process(UNZSTD, &output[..size], &mut decoded, &mut [0; 8]),
            None
        );
    }
}

#[test]
fn bad_frame_cannot_dispatch_a_valid_prefix() {
    for bad in [
        &[0][..],
        &[1, 7, 3],
        &[128],
        &[129, 0, 1],
        &[255; 5],
        &[4, 1, 2],
    ] {
        let mut output = vec![0; 100];
        let size = process(ZSTD, bad, &mut output, &mut []).unwrap();
        let mut dst = vec![0; bad.len()];
        assert_eq!(
            process(UNZSTD, &output[..size], &mut dst, &mut [0; 8]),
            None
        );
    }
    let input = vec![0; 512 * 1024 + 1];
    assert_eq!(process(LZ4, &input, &mut [0; 100], &mut []), None);
}

#[test]
fn cfb8_nist_vector_and_feedback() {
    // NIST SP 800-38A F.3.7, first 16 bytes
    let mut state = [
        0x2b, 0x7e, 0x15, 0x16, 0x28, 0xae, 0xd2, 0xa6, 0xab, 0xf7, 0x15, 0x88, 0x09, 0xcf, 0x4f,
        0x3c, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15,
    ];
    let plain = [
        0x6b, 0xc1, 0xbe, 0xe2, 0x2e, 0x40, 0x9f, 0x96, 0xe9, 0x3d, 0x7e, 0x11, 0x73, 0x93, 0x17,
        0x2a,
    ];
    let cipher = [
        0x3b, 0x79, 0x42, 0x4c, 0x9c, 0x0d, 0xd4, 0x36, 0xba, 0xce, 0x9e, 0x0e, 0xd4, 0x58, 0x6a,
        0x4f,
    ];
    let mut output = [0; 16];
    assert_eq!(process(ENCRYPT, &plain, &mut output, &mut state), Some(16));
    assert_eq!(output, cipher);
    assert_eq!(process(DECRYPT, &cipher, &mut output, &mut state), Some(16));
    assert_eq!(output, plain);
    assert_eq!(
        process(ENCRYPT, &plain, &mut output, &mut state[..31]),
        None
    );
}

#[test]
fn batched_decrypt_matches_serial_across_fragment_boundaries() {
    let key = [0x27; 16];
    let iv = [0xf5; 16];
    let mut serial = cfb8::Decryptor::<aes::Aes128>::new_from_slices(&key, &iv).unwrap();
    let mut state = [0u8; 32];
    state[..16].copy_from_slice(&key);
    state[16..].copy_from_slice(&iv);
    for n in [
        1usize, 7, 15, 16, 17, 63, 64, 65, 8191, 8192, 8193, 65536, 524288,
    ] {
        let input: Vec<u8> = (0..n).map(|i| (i * 29 + n) as u8).collect();
        let mut expected = vec![0; n];
        let mut actual = vec![0; n];
        serial.decrypt_b2b(&input, &mut expected).unwrap();
        let before = state;
        assert_eq!(process(DECRYPT, &input, &mut actual, &mut state), Some(n));
        assert_eq!(state, before);
        assert_eq!(actual, expected, "fragment length {n}");
        // Simulate the caller advancing only after an accepted result.
        let keep = n.min(16);
        state.copy_within(16 + keep..32, 16);
        state[32 - keep..].copy_from_slice(&input[n - keep..]);
    }
}

#[test]
fn zlib_interop() {
    let src = sample(16);
    let mut dst = vec![0; src.len() + 128];
    let n = process(ZLIB, &src, &mut dst, &mut []).unwrap();
    let mut check = vec![0; src.len()];
    assert_eq!(
        libdeflater::Decompressor::new()
            .zlib_decompress(&dst[..n], &mut check)
            .unwrap(),
        src.len()
    );
    assert_eq!(src, check);
}

#[test]
fn abi_rejects_aliases_and_bad_sizes() {
    let mut buf = [0u8; 64];
    let p = buf.as_mut_ptr();
    for len in [-1, 0, 64, i32::MAX] {
        assert_eq!(
            unsafe { nephritis_net_v1(ZLIB, p, len, p, 64, std::ptr::null_mut(), 0) },
            -1
        );
    }
}
