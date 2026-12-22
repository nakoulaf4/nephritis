//! Reuse a finished independent compression result only for byte-identical
//! chunk and light payloads on the same event loop. No packet is held back.
use std::cell::RefCell;
use std::time::{Duration, Instant};

const SLOTS: usize = 32;
const CAPACITY: usize = 1024 * 1024;
const MAX_AGE: Duration = Duration::from_millis(50);

thread_local! {
    static CACHE: RefCell<Cache> = RefCell::new(Cache::new(Instant::now()));
}

struct Cache {
    since: Instant,
    data: Vec<u8>,
    offsets: [usize; SLOTS + 1],
    lengths: [usize; SLOTS],
    codecs: [i32; SLOTS],
    used: usize,
}

impl Cache {
    fn new(now: Instant) -> Self {
        Self {
            since: now,
            data: Vec::with_capacity(CAPACITY),
            offsets: [0; SLOTS + 1],
            lengths: [0; SLOTS],
            codecs: [0; SLOTS],
            used: 0,
        }
    }

    fn reset(&mut self, now: Instant) {
        self.since = now;
        self.used = 0;
        self.data.clear();
    }

    fn encode(
        &mut self,
        now: Instant,
        codec: i32,
        src: &[u8],
        dst: &mut [u8],
        compress: impl FnOnce(&mut [u8]) -> Option<usize>,
    ) -> Option<usize> {
        if now.duration_since(self.since) >= MAX_AGE {
            self.reset(now);
        }
        for i in (0..self.used).rev() {
            if self.lengths[i] != src.len() || self.codecs[i] != codec {
                continue;
            }
            let begin = self.offsets[i];
            let mid = begin + src.len();
            if &self.data[begin..mid] == src {
                let encoded = &self.data[mid..self.offsets[i + 1]];
                dst.get_mut(..encoded.len())?.copy_from_slice(encoded);
                return Some(encoded.len());
            }
        }
        let n = compress(dst)?;
        let required = src.len() + n;
        if required <= CAPACITY && n < src.len() {
            if self.used == SLOTS || self.data.len() + required > CAPACITY {
                self.reset(now);
            }
            self.data.extend_from_slice(src);
            self.data.extend_from_slice(&dst[..n]);
            self.lengths[self.used] = src.len();
            self.codecs[self.used] = codec;
            self.used += 1;
            self.offsets[self.used] = self.data.len();
        }
        Some(n)
    }
}

pub fn encode(
    codec: i32,
    src: &[u8],
    dst: &mut [u8],
    compress: impl FnOnce(&mut [u8]) -> Option<usize>,
) -> Option<usize> {
    if !(8192..=CAPACITY / 2).contains(&src.len()) {
        return compress(dst);
    }
    CACHE.with(|c| {
        c.borrow_mut()
            .encode(Instant::now(), codec, src, dst, compress)
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn keys_include_all_bytes_and_codec_and_expire() {
        let now = Instant::now();
        let mut cache = Cache::new(now);
        let mut out = [0; 16];
        let mut input = [23; 16384];
        let hit = |_: &mut [u8]| -> Option<usize> { panic!("unexpected miss") };
        let miss = |dst: &mut [u8]| {
            dst[..3].copy_from_slice(b"abc");
            Some(3)
        };
        assert_eq!(cache.encode(now, 1, &input, &mut out, miss), Some(3));
        out.fill(0);
        assert_eq!(cache.encode(now, 1, &input, &mut out, hit), Some(3));
        assert_eq!(&out[..3], b"abc");
        assert_eq!(cache.encode(now, 1, &input, &mut out[..2], hit), None);
        assert_eq!(cache.encode(now, 2, &input, &mut out, |_| None), None);
        input[16383] ^= 1;
        assert_eq!(cache.encode(now, 1, &input, &mut out, |_| None), None);
        input[16383] ^= 1;
        assert_eq!(
            cache.encode(now + MAX_AGE, 1, &input, &mut out, |_| None),
            None
        );
    }

    #[test]
    fn bounded_storage_survives_rollover() {
        let now = Instant::now();
        let mut cache = Cache::new(now);
        let mut out = [0; 128];
        for len in [8192, 180_000] {
            for n in 0..100 {
                let input = vec![n; len];
                assert_eq!(
                    cache.encode(now, 3, &input, &mut out, |dst| {
                        dst.fill(n);
                        Some(128)
                    }),
                    Some(128)
                );
                out.fill(0);
                assert_eq!(cache.encode(now, 3, &input, &mut out, |_| None), Some(128));
                assert_eq!(out, [n; 128]);
                assert!(cache.data.len() <= CAPACITY && cache.used <= SLOTS);
            }
        }
    }
}
