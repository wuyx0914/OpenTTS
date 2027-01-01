//! JNI bridge for OpenTTS: pokka-core (bgub/pokka, Apache-2.0) behind a handful of C-style entry
//! points on `dev.wuyx.opentts.engine.PokkaNative`. Every call is wrapped in `catch_unwind` so a
//! Rust panic becomes a Java `RuntimeException` instead of aborting the app process.
//!
//! Pipeline mirrors pokka-py's `generate()`: detect language → chunk text by token budget →
//! frontend-encode each chunk → `Runtime::synthesize` → `ChunkAccumulator` (edge fades, pauses).

use jni::objects::{JClass, JFloatArray, JLongArray, JObjectArray, JString};
use jni::sys::jlong;
use jni::JNIEnv;
use pokka_core::audio::{max_pause_samples, short_chunk_silence_samples, ChunkAccumulator, DEFAULT_FADE_SAMPLES};
use pokka_core::frontend::{detect_language, PokkaFrontend};
use pokka_core::{chunking, default_chunk_max_steps, GenParams, GenStats, Runtime};
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::Path;
use std::sync::Mutex;

struct Pokka {
    runtime: Runtime,
    frontend: PokkaFrontend,
    last_stats: Mutex<GenStats>,
}

impl Pokka {
    fn new(dir: &str, backend: &str) -> Result<Self, String> {
        let runtime = Runtime::new(Path::new(dir), true, backend)?;
        let frontend = PokkaFrontend::from_bundle_dir(dir)?;
        Ok(Pokka { runtime, frontend, last_stats: Mutex::new(GenStats::default()) })
    }

    /// Zero-shot voice: `[T, 32]` Mimi latents from 24 kHz mono PCM.
    fn encode_voice(&self, samples: &[f32]) -> Result<Vec<f32>, String> {
        self.runtime.encode_voice(samples)
    }

    fn synthesize(
        &self,
        text: &str,
        language: &str,
        voice_latents: Option<&[f32]>,
        voice_id: Option<&str>,
        seed: u64,
    ) -> Result<Vec<f32>, String> {
        let lang = if language == "auto" { detect_language(text) } else { language };
        let variety = if lang == "en" { Some("en-US") } else { None };
        let owned_latents;
        let v_lat: &[f32] = match voice_latents {
            Some(v) if !v.is_empty() => v,
            _ => {
                let key = voice_id.filter(|s| !s.is_empty()).unwrap_or(lang);
                let (_, lat) = self.runtime.resolve_voice(key, variety)?;
                owned_latents = lat.to_vec();
                &owned_latents
            }
        };
        let max_tok = chunking::default_max_tokens(lang);
        let mut cache: std::collections::HashMap<String, Vec<u32>> = std::collections::HashMap::new();
        let mut count = |s: &str| -> Result<usize, String> {
            if let Some(ids) = cache.get(s) {
                return Ok(ids.len());
            }
            let ids = self.frontend.encode(lang, s, variety);
            let len = ids.len();
            cache.insert(s.to_string(), ids);
            Ok(len)
        };
        let plan = chunking::split_chunks(text, max_tok, true, 25, false, &mut count)?;
        let chunks: Vec<(Vec<u32>, bool, Option<usize>)> = plan
            .into_iter()
            .map(|chunk| {
                let ids = match cache.remove(&chunk.text) {
                    Some(ids) => ids,
                    None => self.frontend.encode(lang, &chunk.text, variety),
                };
                let max_sil = short_chunk_silence_samples(&chunk.text, ids.len());
                Ok((ids, chunk.paragraph_end, max_sil))
            })
            .collect::<Result<_, String>>()?;

        let max_pause = max_pause_samples(Some(0.6)).map_err(|e| e.to_string())?;
        let mut acc = ChunkAccumulator::new(DEFAULT_FADE_SAMPLES, max_pause);
        let n = chunks.len();
        let mut total = GenStats::default();
        for (ci, (ids, is_para, max_sil)) in chunks.into_iter().enumerate() {
            let params = GenParams {
                max_steps: default_chunk_max_steps(ids.len()),
                chunk_frames: 8,
                seed: seed.wrapping_add(ci as u64),
                ..GenParams::default()
            };
            let (wav, st, _) = self.runtime.synthesize_with_attn(&ids, v_lat, &params, max_sil, false)?;
            if ci == 0 {
                total.ttfa_ms = st.ttfa_ms;
            }
            total.prefill_ms += st.prefill_ms;
            total.steps += st.steps;
            total.total_ms += st.total_ms;
            total.samples += st.samples;
            acc.push_chunk(&wav, None, &[], is_para, ci + 1 == n);
        }
        *self.last_stats.lock().unwrap() = total;
        Ok(acc.pcm)
    }
}

fn handle(h: jlong) -> &'static mut Pokka {
    unsafe { &mut *(h as *mut Pokka) }
}

fn run<T, R>(env: &mut JNIEnv, f: impl FnOnce(T) -> Result<R, String>, arg: T) -> Option<R> {
    match catch_unwind(AssertUnwindSafe(|| f(arg))) {
        Ok(Ok(v)) => Some(v),
        Ok(Err(e)) => {
            let _ = env.throw_new("java/lang/RuntimeException", &e);
            None
        }
        Err(p) => {
            let msg = p
                .downcast_ref::<String>()
                .cloned()
                .or_else(|| p.downcast_ref::<&str>().map(|s| s.to_string()))
                .unwrap_or_else(|| "pokka panicked".into());
            let _ = env.throw_new("java/lang/RuntimeException", &msg);
            None
        }
    }
}

fn cstr(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(|v| v.to_string_lossy().into_owned()).unwrap_or_default()
}

fn read_floats(env: &mut JNIEnv, arr: &JFloatArray) -> Vec<f32> {
    let n = env.get_array_length(arr).unwrap_or(0) as usize;
    let mut buf = vec![0f32; n];
    if n > 0 {
        let _ = env.get_float_array_region(arr, 0, &mut buf);
    }
    buf
}

#[no_mangle]
pub extern "system" fn Java_dev_wuyx_opentts_engine_PokkaNative_nativeCreate<'local>(
    mut env: JNIEnv<'local>,
    _: JClass<'local>,
    dir: JString<'local>,
    backend: JString<'local>,
) -> jlong {
    let dir = cstr(&mut env, &dir);
    let backend = cstr(&mut env, &backend);
    match run(&mut env, |(d, b)| Pokka::new(&d, &b).map(Box::new), (dir, backend)) {
        Some(b) => Box::into_raw(b) as jlong,
        None => 0,
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_wuyx_opentts_engine_PokkaNative_nativeDestroy<'local>(mut env: JNIEnv<'local>, _: JClass<'local>, h: jlong) {
    if h != 0 {
        let _ = run(&mut env, |_| -> Result<(), String> {
            drop(unsafe { Box::from_raw(h as *mut Pokka) });
            Ok(())
        }, ());
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_wuyx_opentts_engine_PokkaNative_nativeEncodeVoice<'local>(
    mut env: JNIEnv<'local>,
    _: JClass<'local>,
    h: jlong,
    samples: JFloatArray<'local>,
) -> JFloatArray<'local> {
    let input = read_floats(&mut env, &samples);
    let out = run(&mut env, move |s| handle(h).encode_voice(&s), input).unwrap_or_default();
    write_floats(&mut env, &out)
}

/// Returns 24 kHz mono PCM. `latents` (from nativeEncodeVoice) wins over `voiceId`.
#[no_mangle]
pub extern "system" fn Java_dev_wuyx_opentts_engine_PokkaNative_nativeSynthesize<'local>(
    mut env: JNIEnv<'local>,
    _: JClass<'local>,
    h: jlong,
    text: JString<'local>,
    lang: JString<'local>,
    latents: JFloatArray<'local>,
    voice_id: JString<'local>,
    seed: jlong,
) -> JFloatArray<'local> {
    let text = cstr(&mut env, &text);
    let lang = cstr(&mut env, &lang);
    let lat = read_floats(&mut env, &latents);
    let vid = cstr(&mut env, &voice_id);
    let out = run(
        &mut env,
        move |t| handle(h).synthesize(&t, &lang, Some(&lat), Some(&vid), seed as u64),
        text,
    )
    .unwrap_or_default();
    write_floats(&mut env, &out)
}

/// `[totalMs, audioSamples, ttfaMsX10, steps, prefillMsX10]` of the last nativeSynthesize call.
#[no_mangle]
pub extern "system" fn Java_dev_wuyx_opentts_engine_PokkaNative_nativeLastStats<'local>(
    mut env: JNIEnv<'local>,
    _: JClass<'local>,
    h: jlong,
) -> JLongArray<'local> {
    let s = handle(h).last_stats.lock().unwrap();
    let v = [
        s.total_ms as jlong,
        s.samples as jlong,
        (s.ttfa_ms * 10.0) as jlong,
        s.steps as jlong,
        (s.prefill_ms * 10.0) as jlong,
    ];
    let arr = env.new_long_array(v.len() as i32).unwrap_or_default();
    let _ = env.set_long_array_region(&arr, 0, &v);
    arr
}

#[no_mangle]
pub extern "system" fn Java_dev_wuyx_opentts_engine_PokkaNative_nativeListVoices<'local>(
    mut env: JNIEnv<'local>,
    _: JClass<'local>,
    h: jlong,
) -> JObjectArray<'local> {
    let voices = handle(h).runtime.list_voices();
    let empty = env.new_string("").unwrap_or_default();
    let arr = env.new_object_array(voices.len() as i32, "java/lang/String", &empty).unwrap_or_default();
    for (i, v) in voices.iter().enumerate() {
        if let Ok(s) = env.new_string(v) {
            let _ = env.set_object_array_element(&arr, i as i32, &s);
        }
    }
    arr
}

fn write_floats<'local>(env: &mut JNIEnv<'local>, out: &[f32]) -> JFloatArray<'local> {
    let arr = env.new_float_array(out.len() as i32).unwrap_or_default();
    if !out.is_empty() {
        let _ = env.set_float_array_region(&arr, 0, out);
    }
    arr
}

/// Loaded-and-linked probe for the Kotlin side.
#[no_mangle]
pub extern "system" fn Java_dev_wuyx_opentts_engine_PokkaNative_nativeSelfTest<'local>(_env: JNIEnv<'local>, _: JClass<'local>) -> jni::sys::jboolean {
    1 as jni::sys::jboolean
}
