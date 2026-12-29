/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

//! MT6878 (Nothing CMF Phone 1 / Tetris) Rust Power HAL mode and boost extension.
//! Drives MT6878's two CPU clusters (policy0: 4x A55 up to 2.0 GHz, policy4: 4x A78 up to 2.5 GHz),
//! DVFSRC memory frequency, GED DVFS margin, and double-tap-to-wake property.

use android_hardware_power::aidl::android::hardware::power::{Boost::Boost, Mode::Mode};
use log::{info, warn};
use std::ffi::CString;
use std::fs;
use std::sync::{Condvar, LazyLock, Mutex};
use std::thread;
use std::time::{Duration, Instant};

/// Per-cluster values in kHz: efficiency (policy0: cpu0-3), super (policy4: cpu4-7).
type Freqs = [i64; 2];

// Battery Saver CPU limits (stock max: 2000000 / 2500000 kHz).
const LOW_POWER_MAX: Freqs = [1_500_000, 1_600_000];
// App launch CPU floor boost (mirrors MT6878 powerhint.json LAUNCH).
const LAUNCH_MIN: Freqs = [1_500_000, 2_000_000];
const LAUNCH_MAX_DURATION: Duration = Duration::from_millis(1500);
// Game loading CPU floor boost (capped by GAME_LOADING_MAX if framework never clears it).
const GAME_LOADING_MIN: Freqs = [1_400_000, 1_800_000];
const GAME_LOADING_MAX: Duration = Duration::from_millis(10_000);
// Brief interaction CPU floor boost for snappy touch/scroll initiation (matches MT6878 stock).
const INTERACTION_MIN: Freqs = [1_500_000, 1_700_000];
const INTERACTION_MIN_MS: u64 = 150;
const INTERACTION_MAX_MS: u64 = 1500;
// Expensive rendering (QS/window blur) CPU floor for smooth 120 Hz shade composition.
const EXPENSIVE_RENDERING_MIN: Freqs = [1_200_000, 1_800_000];
// Low-latency audio CPU floor.
const AUDIO_LOW_LATENCY_MIN: Freqs = [1_050_000, 1_000_000];

const CPUFREQ: &str = "/sys/devices/system/cpu/cpufreq";
const DVFSRC_SET_FREQ: &str =
    "/sys/devices/platform/soc/1c00f000.dvfsrc/mtk-dvfsrc-devfreq/devfreq/mtk-dvfsrc-devfreq/userspace/set_freq";
const GED_DVFS_MARGIN: &str = "/sys/kernel/ged/hal/timer_base_dvfs_margin";

const DVFSRC_HIGH_FREQ: i64 = 4_266_000_000;
const GED_MARGIN_IDLE: i64 = 30;
const GED_MARGIN_INTERACTION: i64 = 48;
const GED_MARGIN_RENDERING: i64 = 53;
const GED_MARGIN_LAUNCH: i64 = 57;

fn cluster_value(freqs: Freqs, cluster: usize) -> i64 {
    freqs.get(cluster).copied().unwrap_or(0)
}

fn read_int(path: &str) -> Option<i64> {
    fs::read_to_string(path).ok()?.trim().parse().ok()
}

fn write_int(path: &str, value: i64) -> bool {
    match fs::write(path, value.to_string()) {
        Ok(()) => true,
        Err(e) => {
            warn!("Cannot write {value} to {path}: {e}");
            false
        }
    }
}

fn set_sysprop(name: &str, value: &str) {
    let (Ok(c_name), Ok(c_val)) = (CString::new(name), CString::new(value)) else {
        return;
    };
    // SAFETY: Both pointers are valid NUL-terminated C strings.
    let ret = unsafe { libc::__system_property_set(c_name.as_ptr(), c_val.as_ptr()) };
    if ret != 0 {
        warn!("Cannot set property {name}={value} (ret={ret})");
    }
}

/// cpufreq policy directories, ordered by their first CPU (policy0, policy4 on MT6878).
fn cpufreq_policies() -> Vec<String> {
    let mut policies: Vec<(u32, String)> = fs::read_dir(CPUFREQ)
        .into_iter()
        .flatten()
        .flatten()
        .filter_map(|entry| {
            let name = entry.file_name().into_string().ok()?;
            let cpu = name.strip_prefix("policy")?.parse().ok()?;
            Some((cpu, format!("{CPUFREQ}/{name}")))
        })
        .collect();
    policies.sort();
    policies.into_iter().map(|(_, path)| path).collect()
}

struct Policy {
    min_freq: String,
    max_freq: String,
    bottom: i64,
    top: i64,
    applied_min: i64,
    applied_max: i64,
}

#[derive(Default)]
struct Limits {
    policies: Vec<Policy>,
    interactive: bool,
    low_power: bool,
    audio_low_latency: bool,
    expensive_rendering: bool,
    launch_until: Option<Instant>,
    loading_until: Option<Instant>,
    interaction_until: Option<Instant>,
    applied_dvfsrc: i64,
    applied_ged_margin: i64,
}

impl Limits {
    fn next_expiry(&self) -> Option<Instant> {
        [self.launch_until, self.loading_until, self.interaction_until]
            .into_iter()
            .flatten()
            .min()
    }

    fn expire(&mut self, now: Instant) -> bool {
        let mut changed = false;
        if self.launch_until.is_some_and(|t| now >= t) {
            self.launch_until = None;
            changed = true;
        }
        if self.loading_until.is_some_and(|t| now >= t) {
            self.loading_until = None;
            changed = true;
        }
        if self.interaction_until.is_some_and(|t| now >= t) {
            self.interaction_until = None;
            changed = true;
        }
        changed
    }

    fn apply(&mut self) {
        let active_boosts = self.interactive && !self.low_power;
        let launch = active_boosts && self.launch_until.is_some();
        let loading = active_boosts && self.loading_until.is_some();
        let interaction = active_boosts && self.interaction_until.is_some();
        let audio = !self.low_power && self.audio_low_latency;

        for (c, policy) in self.policies.iter_mut().enumerate() {
            let mut max = policy.top;
            if self.low_power {
                max = max.min(cluster_value(LOW_POWER_MAX, c));
            }
            if max > 0 && max != policy.applied_max && write_int(&policy.max_freq, max) {
                policy.applied_max = max;
            }

            let mut min = policy.bottom;
            if audio {
                min = min.max(cluster_value(AUDIO_LOW_LATENCY_MIN, c));
            }
            if interaction {
                min = min.max(cluster_value(INTERACTION_MIN, c));
            }
            if active_boosts && self.expensive_rendering {
                min = min.max(cluster_value(EXPENSIVE_RENDERING_MIN, c));
            }
            if loading {
                min = min.max(cluster_value(GAME_LOADING_MIN, c));
            }
            if launch {
                min = min.max(cluster_value(LAUNCH_MIN, c));
            }
            min = min.min(max);
            if min > 0 && min != policy.applied_min && write_int(&policy.min_freq, min) {
                policy.applied_min = min;
            }
        }

        let dvfsrc = if launch || loading || (active_boosts && self.expensive_rendering) {
            DVFSRC_HIGH_FREQ
        } else {
            0
        };
        if dvfsrc != self.applied_dvfsrc && write_int(DVFSRC_SET_FREQ, dvfsrc) {
            self.applied_dvfsrc = dvfsrc;
        }

        let ged_margin = if !active_boosts {
            GED_MARGIN_IDLE
        } else if launch || loading {
            GED_MARGIN_LAUNCH
        } else if self.expensive_rendering {
            GED_MARGIN_RENDERING
        } else if interaction {
            GED_MARGIN_INTERACTION
        } else {
            GED_MARGIN_IDLE
        };
        if ged_margin != self.applied_ged_margin && write_int(GED_DVFS_MARGIN, ged_margin) {
            self.applied_ged_margin = ged_margin;
        }
    }
}

struct Controller {
    limits: Mutex<Limits>,
    changed: Condvar,
}

static CONTROLLER: LazyLock<Controller> = LazyLock::new(|| {
    let policies = cpufreq_policies()
        .into_iter()
        .filter_map(|dir| {
            Some(Policy {
                bottom: read_int(&format!("{dir}/cpuinfo_min_freq"))?,
                top: read_int(&format!("{dir}/cpuinfo_max_freq"))?,
                min_freq: format!("{dir}/scaling_min_freq"),
                max_freq: format!("{dir}/scaling_max_freq"),
                applied_min: 0,
                applied_max: 0,
            })
        })
        .collect();
    let mut limits = Limits {
        policies,
        interactive: true,
        applied_dvfsrc: -1,
        applied_ged_margin: -1,
        ..Default::default()
    };
    limits.apply();
    thread::Builder::new()
        .name("power-ext-timer".to_owned())
        .spawn(expire_loop)
        .expect("Failed to start MT6878 power timer thread");
    Controller { limits: Mutex::new(limits), changed: Condvar::new() }
});

fn expire_loop() {
    let mut limits = CONTROLLER.limits.lock().unwrap();
    loop {
        let now = Instant::now();
        if limits.expire(now) {
            limits.apply();
        }
        limits = match limits.next_expiry() {
            None => CONTROLLER.changed.wait(limits).unwrap(),
            Some(until) => {
                let timeout = until.saturating_duration_since(now);
                CONTROLLER.changed.wait_timeout(limits, timeout).unwrap().0
            }
        };
    }
}

impl Controller {
    fn set_low_power(&self, enabled: bool) {
        let mut limits = self.limits.lock().unwrap();
        if enabled == limits.low_power {
            return;
        }
        limits.low_power = enabled;
        if enabled {
            limits.launch_until = None;
            limits.loading_until = None;
            limits.interaction_until = None;
        }
        limits.apply();
        info!("MT6878 battery saver CPU cap {}", if enabled { "on" } else { "off" });
    }

    fn set_interactive(&self, enabled: bool) {
        let mut limits = self.limits.lock().unwrap();
        if enabled == limits.interactive {
            return;
        }
        limits.interactive = enabled;
        if !enabled {
            limits.launch_until = None;
            limits.loading_until = None;
            limits.interaction_until = None;
        }
        limits.apply();
    }

    fn set_launch(&self, enabled: bool) {
        let mut limits = self.limits.lock().unwrap();
        limits.launch_until = (enabled && limits.interactive && !limits.low_power)
            .then(|| Instant::now() + LAUNCH_MAX_DURATION);
        limits.apply();
        self.changed.notify_one();
    }

    fn set_game_loading(&self, enabled: bool) {
        let mut limits = self.limits.lock().unwrap();
        limits.loading_until = (enabled && limits.interactive && !limits.low_power)
            .then(|| Instant::now() + GAME_LOADING_MAX);
        limits.apply();
        self.changed.notify_one();
    }

    fn set_audio_low_latency(&self, enabled: bool) {
        let mut limits = self.limits.lock().unwrap();
        limits.audio_low_latency = enabled;
        limits.apply();
        set_sysprop("vendor.powerhal.audio", if enabled { "AUDIO_STREAMING_LOW_LATENCY" } else { "" });
    }

    fn set_expensive_rendering(&self, enabled: bool) {
        let mut limits = self.limits.lock().unwrap();
        limits.expensive_rendering = enabled;
        limits.apply();
        set_sysprop("vendor.powerhal.rendering", if enabled { "EXPENSIVE_RENDERING" } else { "" });
    }

    fn interaction(&self, duration_ms: i32) {
        let mut limits = self.limits.lock().unwrap();
        if !limits.interactive || limits.low_power {
            return;
        }
        let ms = (duration_ms.max(0) as u64).clamp(INTERACTION_MIN_MS, INTERACTION_MAX_MS);
        let until = Instant::now() + Duration::from_millis(ms);
        limits.interaction_until = Some(limits.interaction_until.map_or(until, |cur| cur.max(until)));
        limits.apply();
        self.changed.notify_one();
    }
}

/// Some(supported) for the modes this extension handles.
pub fn is_mode_supported(mode: Mode) -> Option<bool> {
    match mode {
        Mode::LOW_POWER
        | Mode::LAUNCH
        | Mode::INTERACTIVE
        | Mode::GAME_LOADING
        | Mode::EXPENSIVE_RENDERING
        | Mode::AUDIO_STREAMING_LOW_LATENCY
        | Mode::DOUBLE_TAP_TO_WAKE => Some(true),
        _ => None,
    }
}

/// Returns true when the mode was fully handled here and common handling must be skipped.
/// Returns false for Mode::EXPENSIVE_RENDERING so Laminar's GPU floor stream voting also runs.
pub fn set_mode(mode: Mode, enabled: bool) -> bool {
    match mode {
        Mode::LOW_POWER => {
            CONTROLLER.set_low_power(enabled);
            true
        }
        Mode::INTERACTIVE => {
            CONTROLLER.set_interactive(enabled);
            true
        }
        Mode::LAUNCH => {
            CONTROLLER.set_launch(enabled);
            true
        }
        Mode::GAME_LOADING => {
            CONTROLLER.set_game_loading(enabled);
            true
        }
        Mode::AUDIO_STREAMING_LOW_LATENCY => {
            CONTROLLER.set_audio_low_latency(enabled);
            true
        }
        Mode::DOUBLE_TAP_TO_WAKE => {
            set_sysprop("vendor.touch.double_tap_to_wake", if enabled { "1" } else { "0" });
            true
        }
        Mode::EXPENSIVE_RENDERING => {
            CONTROLLER.set_expensive_rendering(enabled);
            false
        }
        _ => false,
    }
}

/// Some(supported) for the boosts this extension handles.
pub fn is_boost_supported(boost: Boost) -> Option<bool> {
    match boost {
        Boost::INTERACTION | Boost::DISPLAY_UPDATE_IMMINENT => Some(true),
        _ => None,
    }
}

/// Applies a timed boost hint for the MT6878 clusters and GED margin.
pub fn set_boost(boost: Boost, duration_ms: i32) {
    match boost {
        Boost::INTERACTION => CONTROLLER.interaction(duration_ms),
        Boost::DISPLAY_UPDATE_IMMINENT => CONTROLLER.interaction(duration_ms.max(200)),
        _ => {}
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cluster_values_match_mt6878_topology() {
        assert_eq!(cluster_value(LOW_POWER_MAX, 0), 1_500_000);
        assert_eq!(cluster_value(LOW_POWER_MAX, 1), 1_600_000);
        assert_eq!(cluster_value(LOW_POWER_MAX, 2), 0);
        assert_eq!(cluster_value(LAUNCH_MIN, 0), 1_500_000);
        assert_eq!(cluster_value(LAUNCH_MIN, 1), 2_000_000);
    }

    #[test]
    fn mode_support_advertises_mt6878_modes() {
        assert_eq!(is_mode_supported(Mode::LOW_POWER), Some(true));
        assert_eq!(is_mode_supported(Mode::GAME_LOADING), Some(true));
        assert_eq!(is_mode_supported(Mode::LAUNCH), Some(true));
        assert_eq!(is_mode_supported(Mode::DOUBLE_TAP_TO_WAKE), Some(true));
        assert_eq!(is_mode_supported(Mode::EXPENSIVE_RENDERING), Some(true));
        assert_eq!(is_boost_supported(Boost::INTERACTION), Some(true));
    }
}
