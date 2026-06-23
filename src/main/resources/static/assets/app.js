const state = {
    overview: null,
    series: [],
    streamer: null,
    settings: null,
    rejections: [],
    signalRows: [],
    volumeProfile: null,
    signalFilterOptionsLoaded: false,
    refreshTimer: null
};

const INDIA_TZ = "Asia/Kolkata";

document.addEventListener("DOMContentLoaded", () => {
    bindNavigation();
    bindSignalFilters();
    bindVolumeProfileControls();
    document.getElementById("refreshButton").addEventListener("click", () => loadDashboard(true));
    window.addEventListener("resize", () => drawMarketChart(state.series));
    loadSignalFilterOptionsOnce();
    loadDashboard(false);
    state.refreshTimer = window.setInterval(() => loadDashboard(false), 20000);
});

function bindNavigation() {
    const links = document.querySelectorAll("[data-module]");
    links.forEach((link) => {
        link.addEventListener("click", (event) => {
            event.preventDefault();
            activateModule(link.dataset.module);
            history.replaceState(null, "", `#${link.dataset.module}`);
        });
    });

    document.querySelectorAll("[data-jump]").forEach((link) => {
        link.addEventListener("click", (event) => {
            event.preventDefault();
            activateModule(link.dataset.jump);
            history.replaceState(null, "", `#${link.dataset.jump}`);
        });
    });

    const initial = window.location.hash.replace("#", "") || "dashboard";
    activateModule(initial);
}

function activateModule(moduleName) {
    document.querySelectorAll("[data-module]").forEach((link) => {
        link.classList.toggle("active", link.dataset.module === moduleName);
    });
    document.querySelectorAll(".module-panel").forEach((panel) => {
        panel.classList.toggle("active", panel.id === `module-${moduleName}`);
    });
    if (moduleName === "volume-profile" && !state.volumeProfile) {
        loadVolumeProfileOnly(false);
    }
}

function bindSignalFilters() {
    const form = document.getElementById("signalFilters");
    if (!form) {
        return;
    }

    form.addEventListener("submit", (event) => {
        event.preventDefault();
        loadSignalsOnly(true);
    });

    form.querySelectorAll("select, input").forEach((field) => {
        field.addEventListener("change", () => loadSignalsOnly(false));
    });

    document.getElementById("clearSignalFilters").addEventListener("click", () => {
        form.reset();
        document.getElementById("filterLimit").value = "100";
        loadSignalsOnly(true);
    });
}

function bindVolumeProfileControls() {
    const form = document.getElementById("volumeProfileControls");
    if (!form) {
        return;
    }
    form.addEventListener("submit", (event) => {
        event.preventDefault();
        loadVolumeProfileOnly(true);
    });
}

async function loadDashboard(manual) {
    setApiStatus("loading", "Refreshing dashboard API");

    const requests = await Promise.allSettled([
        fetchJson("/api/dashboard/overview?signalLimit=50"),
        fetchJson("/api/dashboard/market-series?limit=140"),
        fetchJson("/api/dashboard/streamer"),
        fetchJson("/api/dashboard/settings"),
        fetchJson("/api/dashboard/strategy-rejections?days=10"),
        fetchJson(buildSignalUrl()),
        fetchJson(buildAtmVolumeProfileUrl())
    ]);

    const [overview, series, streamer, settings, rejections, signals, volumeProfile] = requests;
    const failures = requests.filter((request) => request.status === "rejected");

    if (overview.status === "fulfilled") {
        state.overview = overview.value;
        renderOverview(overview.value);
    }

    if (series.status === "fulfilled") {
        state.series = series.value.items || [];
        renderSeries(state.series);
    }

    if (streamer.status === "fulfilled") {
        state.streamer = streamer.value;
        renderStreamer(streamer.value);
    }

    if (settings.status === "fulfilled") {
        state.settings = settings.value;
        renderSettings(settings.value);
    }

    if (rejections.status === "fulfilled") {
        state.rejections = rejections.value.items || [];
        renderRejections(state.rejections);
    }

    if (signals.status === "fulfilled") {
        state.signalRows = signals.value.items || [];
        renderSignalRows("signalRows", state.signalRows, false);
        text("signalCount", `${state.signalRows.length} rows`);
    }

    if (volumeProfile.status === "fulfilled") {
        state.volumeProfile = volumeProfile.value;
        renderVolumeProfile(volumeProfile.value);
    }

    if (failures.length > 0) {
        setApiStatus("bad", `${failures.length} dashboard request(s) failed`);
        showToast(failures[0].reason.message || "Dashboard refresh failed");
        return;
    }

    setApiStatus("good", "Dashboard API connected");
    text("lastUpdated", formatTime(new Date()));
    if (manual) {
        showToast("Dashboard refreshed");
    }
}

async function loadVolumeProfileOnly(manual) {
    text("volumeProfileSnapshot", "Loading...");
    try {
        const data = await fetchJson(buildAtmVolumeProfileUrl());
        state.volumeProfile = data;
        renderVolumeProfile(data);
        if (manual) {
            showToast("Volume profile refreshed");
        }
    } catch (error) {
        text("volumeProfileSnapshot", "Profile failed");
        showToast(error.message || "Unable to load ATM volume profile");
    }
}

async function loadSignalFilterOptionsOnce() {
    try {
        const data = await fetchJson("/api/dashboard/signal-filter-options?days=0");
        populateSignalFilterOptions(mergeSignalFilterOptions(data.options || {}, state.signalRows));
        state.signalFilterOptionsLoaded = true;
    } catch (error) {
        // The first overview response will still seed dropdowns from visible signal rows.
    }
}

async function loadSignalsOnly(manual) {
    text("signalCount", "Loading...");
    try {
        const data = await fetchJson(buildSignalUrl());
        state.signalRows = data.items || [];
        renderSignalRows("signalRows", state.signalRows, false);
        text("signalCount", `${state.signalRows.length} rows`);
        if (manual) {
            showToast("Signal filters applied");
        }
    } catch (error) {
        text("signalCount", "Filter failed");
        showToast(error.message || "Unable to load filtered signals");
    }
}

function buildSignalUrl() {
    const params = new URLSearchParams();
    const form = document.getElementById("signalFilters");
    const values = form ? new FormData(form) : new Map([["limit", "100"]]);
    const limit = values.get("limit") || "100";
    params.set("limit", limit);

    ["strategyName", "setupType", "direction", "result", "fromDate", "toDate"].forEach((name) => {
        const value = values.get(name);
        if (value) {
            params.set(name, value);
        }
    });

    return `/api/dashboard/signals?${params.toString()}`;
}

function buildAtmVolumeProfileUrl() {
    const params = new URLSearchParams();
    const bucketSize = document.getElementById("volumeProfileBucketSize")?.value || "1";
    params.set("bucketSize", bucketSize);
    return `/api/dashboard/atm-volume-profile?${params.toString()}`;
}

function populateSignalFilterOptions(options) {
    populateSelect("filterStrategy", options.strategies || [], "All strategies");
    populateSelect("filterSetup", options.setupTypes || [], "All setups");
    populateSelect("filterDirection", unique(["BULLISH", "BEARISH", ...(options.directions || [])]), "All directions");
    populateSelect("filterResult", options.results || [], "All results");
}

function mergeSignalFilterOptions(options, rows) {
    return {
        strategies: unique([...(options.strategies || []), ...rows.map((row) => row.strategy_name)]).sort(),
        setupTypes: unique([...(options.setupTypes || []), ...rows.map((row) => row.setup_type)]).sort(),
        directions: unique([...(options.directions || []), ...rows.map((row) => row.direction)]).sort(),
        results: unique([...(options.results || []), ...rows.map((row) => row.result)]).sort()
    };
}

function currentSignalFilterOptions() {
    return {
        strategies: selectValues("filterStrategy"),
        setupTypes: selectValues("filterSetup"),
        directions: selectValues("filterDirection"),
        results: selectValues("filterResult")
    };
}

function selectValues(id) {
    const select = document.getElementById(id);
    if (!select) {
        return [];
    }
    return Array.from(select.options)
        .map((option) => option.value)
        .filter(Boolean);
}

function populateSelect(id, values, allLabel) {
    const select = document.getElementById(id);
    if (!select) {
        return;
    }
    const selected = select.value;
    select.innerHTML = [
        `<option value="">${escapeHtml(allLabel)}</option>`,
        ...values.map((value) => `<option value="${escapeHtml(value)}">${escapeHtml(value)}</option>`)
    ].join("");
    if (Array.from(select.options).some((option) => option.value === selected)) {
        select.value = selected;
    }
}

async function fetchJson(url) {
    const response = await fetch(url, {headers: {"Accept": "application/json"}});
    if (!response.ok) {
        throw new Error(`${url} returned HTTP ${response.status}`);
    }
    return response.json();
}

function renderOverview(data) {
    const snapshot = data.latestSnapshot || {};
    const health = data.snapshotHealth || {};
    const today = data.todayStats || {};
    const signals = data.recentSignals || [];
    const strategies = data.strategyPerformance || [];

    text("futureClose", formatNumber(snapshot.future_close, 2));
    text("futureVwap", `Session VWAP ${formatNumber(snapshot.future_session_vwap, 2)}`);
    text("directionBias", snapshot.final_direction_bias || "--");
    text("scoreSpread", `Bull ${formatNumber(snapshot.bullish_score, 1)} / Bear ${formatNumber(snapshot.bearish_score, 1)}`);
    text("pcrOi", formatNumber(snapshot.pcr_oi, 2));
    text("oiTotals", `CE ${compact(snapshot.total_ce_oi)} / PE ${compact(snapshot.total_pe_oi)}`);
    text("todayPnl", formatNumber(today.pnl_points, 2));
    text("todayTrades", `${today.trades || 0} trades, ${today.open_trades || 0} open`);
    text("ceClose", formatNumber(snapshot.ce_close, 2));
    text("peClose", formatNumber(snapshot.pe_close, 2));
    text("ceMetrics", `Vol ${compact(snapshot.ce_volume)} / OI chg ${compact(snapshot.ce_oi_change)}`);
    text("peMetrics", `Vol ${compact(snapshot.pe_volume)} / OI chg ${compact(snapshot.pe_oi_change)}`);
    text("callWall", formatNumber(snapshot.nearest_call_wall, 0));
    text("putWall", formatNumber(snapshot.nearest_put_wall, 0));
    text("maxPain", formatNumber(snapshot.max_pain, 0));
    text("snapshotTime", snapshot.time ? `Snapshot ${formatDateTime(snapshot.time)}` : "No snapshot loaded");
    text("snapshotAge", health.snapshot_age_seconds == null ? "--" : `${health.snapshot_age_seconds}s old`);
    text("noTradeReason", snapshot.no_trade_reason || "No blocker reported");

    renderSnapshotDetails(snapshot, health);
    renderBiasStack(snapshot);
    renderSignalRows("dashboardSignalRows", signals.slice(0, 8), true);
    if (!state.signalFilterOptionsLoaded && signals.length > 0) {
        populateSignalFilterOptions(mergeSignalFilterOptions(currentSignalFilterOptions(), signals));
        state.signalFilterOptionsLoaded = true;
    }
    renderStrategyCards(strategies);
}

function renderSeries(items) {
    text("chartPoints", `${items.length} points`);
    drawMarketChart(items);
}

function renderSnapshotDetails(snapshot, health) {
    const details = [
        ["Symbol", snapshot.symbol],
        ["ATM Strike", formatNumber(snapshot.atm_strike, 0)],
        ["Spot Close", formatNumber(snapshot.spot_close, 2)],
        ["Spot RSI", formatNumber(snapshot.spot_rsi, 2)],
        ["Future Spread", formatPercent(snapshot.future_spread_pct)],
        ["Future TBQ/TSQ", formatNumber(snapshot.future_tbq_tsq_ratio, 2)],
        ["CE Delta / IV", `${formatNumber(snapshot.ce_delta, 2)} / ${formatNumber(snapshot.ce_iv, 2)}`],
        ["PE Delta / IV", `${formatNumber(snapshot.pe_delta, 2)} / ${formatNumber(snapshot.pe_iv, 2)}`],
        ["PCR Volume", formatNumber(snapshot.pcr_volume, 2)],
        ["Snapshot Count", compact(health.snapshot_count)]
    ];
    html("snapshotDetails", details.map(([label, value]) => detailBlock(label, value)).join(""));
}

function renderBiasStack(snapshot) {
    const chips = [
        ["Market", snapshot.market_regime],
        ["Volatility", snapshot.volatility_regime],
        ["VWAP", snapshot.vwap_bias],
        ["OI", snapshot.oi_bias],
        ["Premium", snapshot.option_premium_bias],
        ["Liquidity", snapshot.liquidity_bias],
        ["Orderflow", snapshot.future_orderflow_bias]
    ];
    html("biasStack", chips.map(([label, value]) => `<span class="chip">${escapeHtml(label)}: ${escapeHtml(value || "--")}</span>`).join(""));
}

function renderVolumeProfile(data) {
    const snapshot = data.snapshot || {};
    const read = buildVolumeProfileRead(data);
    text("volumeProfileSnapshot", snapshot.time ? `ATM ${formatNumber(snapshot.atm_strike, 0)} @ ${formatDateTime(snapshot.time)}` : "No ATM snapshot");
    text("volumeProfileNote", data.note || "Profile is approximated from 5-second OHLCV candles.");
    renderStrengthSummary(read);
    renderOptionVolumeProfile("ce", data.ce || {}, "CE", read.ce);
    renderOptionVolumeProfile("pe", data.pe || {}, "PE", read.pe);
    renderFinalSuggestion(read);
}

function renderOptionVolumeProfile(prefix, option, label, plan) {
    const profile = option.profile;
    text(`${prefix}ProfileTitle`, `${label} ${option.instrumentName || option.instrumentKey || "--"}`);
    if (!profile || !profile.levels || !profile.levels.length) {
        text(`${prefix}ProfilePoc`, "--");
        text(`${prefix}ProfileVa`, "--");
        text(`${prefix}ProfileVolume`, "--");
        text(`${prefix}ProfileCandles`, "0");
        setReadinessBadge(`${prefix}ReadinessBadge`, "WAIT");
        text(`${prefix}ProfileStatus`, "Profile unavailable");
        text(`${prefix}TriggerAbove`, "--");
        text(`${prefix}PocSupport`, "--");
        text(`${prefix}WeakBelow`, "--");
        text(`${prefix}ProfileSuggestion`, `No 5-second profile data found for ATM ${label}.`);
        setVisible(`${prefix}PocWarning`, false);
        setFlowPill(`${prefix}DeltaStatus`, "Delta proxy --", "neutral");
        setFlowPill(`${prefix}CvdStatus`, "CVD proxy --", "neutral");
        setFlowPill(`${prefix}AbsorptionStatus`, "Absorption --", "neutral");
        html(`${prefix}ProfileLevels`, `<div class="empty-state">No 5-second profile data found for this ATM ${label}.</div>`);
        return;
    }

    text(`${prefix}ProfilePoc`, formatNumber(profile.pointOfControl, 2));
    text(`${prefix}ProfileVa`, `${formatNumber(profile.valueAreaLow, 2)} - ${formatNumber(profile.valueAreaHigh, 2)}`);
    text(`${prefix}ProfileVolume`, compact(profile.totalVolume));
    text(`${prefix}ProfileCandles`, profile.candleCount || 0);
    setReadinessBadge(`${prefix}ReadinessBadge`, plan.readiness);
    text(`${prefix}ProfileStatus`, plan.status);
    text(`${prefix}TriggerAbove`, formatNumber(plan.triggerAbove, 2));
    text(`${prefix}PocSupport`, formatNumber(plan.poc, 2));
    text(`${prefix}WeakBelow`, formatNumber(plan.weakBelow, 2));
    text(`${prefix}ProfileSuggestion`, plan.suggestion);
    setVisible(`${prefix}PocWarning`, plan.nearPoc);
    setFlowPill(`${prefix}DeltaStatus`, plan.flow.delta.label, plan.flow.delta.tone);
    setFlowPill(`${prefix}CvdStatus`, plan.flow.cvd.label, plan.flow.cvd.tone);
    setFlowPill(`${prefix}AbsorptionStatus`, plan.flow.absorption.label, plan.flow.absorption.tone);
    html(`${prefix}ProfileLevels`, profileLevelsHtml(profile));
}

function renderStrengthSummary(read) {
    text("optionStrengthTitle", read.strengthTitle);
    text("strengthCeVolume", compact(read.ce.volume));
    text("strengthPeVolume", compact(read.pe.volume));
    text("strengthRatio", read.volumeRatioLabel);
    text("strengthBias", read.biasLabel);
    setReadinessBadge("tradeReadinessBadge", read.readiness);
    text("tradeReadinessReason", read.readinessReason);
    text("avoidZoneText", read.avoidZone);
}

function renderFinalSuggestion(read) {
    text("finalCurrentRead", read.finalCurrentRead);
    text("finalPreferredAction", read.finalPreferredAction);
    text("finalAvoid", read.finalAvoid);
}

function buildVolumeProfileRead(data) {
    const snapshot = data.snapshot || {};
    const ce = buildOptionPlan("ce", "CE", data.ce || {}, snapshot);
    const pe = buildOptionPlan("pe", "PE", data.pe || {}, snapshot);
    const ceVolume = ce.volume;
    const peVolume = pe.volume;
    const ratio = ceVolume > 0 && peVolume > 0 ? ceVolume / peVolume : null;
    let strengthTitle = "Option Strength: Balanced";
    let biasLabel = "Balanced / No Clear Bias";
    let readiness = "WAIT";
    let readinessReason = "Need both ATM profiles before forming a read.";

    if (ratio != null && ceVolume > peVolume * 1.25) {
        strengthTitle = "Option Strength: CE Stronger";
        biasLabel = "CE Stronger / Bullish Bias";
        readiness = "CE WATCH";
        readinessReason = `CE participation is ${formatRatio(ratio)} higher than PE. Wait for CE premium to break/hold above ${formatNumber(ce.triggerAbove, 2)}.`;
    } else if (ratio != null && peVolume > ceVolume * 1.25) {
        strengthTitle = "Option Strength: PE Stronger";
        biasLabel = "PE Stronger / Bearish Bias";
        readiness = "PE WATCH";
        readinessReason = `PE participation is ${formatRatio(1 / ratio)} higher than CE. Wait for PE premium to break/hold above ${formatNumber(pe.triggerAbove, 2)}.`;
    } else if (ratio != null) {
        readinessReason = `CE/PE profile volume is balanced at ${formatRatio(ratio)}. Wait for a clear value-area breakout.`;
    }

    ce.readiness = readiness === "CE WATCH" ? "CE WATCH" : ce.locationReadiness;
    pe.readiness = readiness === "PE WATCH" ? "PE WATCH" : pe.locationReadiness;
    ce.suggestion = optionSuggestion("CE", ce, readiness === "CE WATCH");
    pe.suggestion = optionSuggestion("PE", pe, readiness === "PE WATCH");

    const avoidZone = avoidZoneText(ce, pe);
    const currentState = ce.nearPoc || pe.nearPoc
        ? "Balanced near POC"
        : ce.aboveValueArea || pe.aboveValueArea
            ? "Breakout watch"
            : "Inside value area / wait";

    return {
        ce,
        pe,
        strengthTitle,
        biasLabel,
        readiness,
        readinessReason,
        volumeRatioLabel: ratio == null ? "--" : formatRatio(ratio),
        avoidZone,
        finalCurrentRead: `${biasLabel}. Current state: ${currentState}.`,
        finalPreferredAction: `CE watch above ${formatNumber(ce.triggerAbove, 2)} with positive flow proxy. PE watch above ${formatNumber(pe.triggerAbove, 2)} with bearish future flow and PE positive flow.`,
        finalAvoid: avoidZone
    };
}

function buildOptionPlan(prefix, label, option, snapshot) {
    const profile = option.profile || {};
    const ltp = numberValue(option.close);
    const poc = numberValue(profile.pointOfControl);
    const valueAreaLow = numberValue(profile.valueAreaLow);
    const valueAreaHigh = numberValue(profile.valueAreaHigh);
    const bucketSize = Math.max(1, Math.abs(numberValue(profile.priceBucketSize) || 1));
    const volume = Number(profile.totalVolume) || 0;
    const flow = flowProxy(option, snapshot, prefix);
    const location = premiumLocation(ltp, valueAreaLow, poc, valueAreaHigh, bucketSize);
    const locationReadiness = location.aboveValueArea ? `${label} WATCH` : "WAIT";

    return {
        label,
        ltp,
        volume,
        poc,
        triggerAbove: valueAreaHigh,
        weakBelow: valueAreaLow,
        status: location.status,
        nearPoc: location.nearPoc,
        aboveValueArea: location.aboveValueArea,
        belowValueArea: location.belowValueArea,
        readiness: locationReadiness,
        locationReadiness,
        flow,
        suggestion: "",
        vwap: numberValue(option.vwap || option.sessionVwap)
    };
}

function premiumLocation(ltp, valueAreaLow, poc, valueAreaHigh, nearThreshold) {
    if (![ltp, valueAreaLow, poc, valueAreaHigh].every(Number.isFinite)) {
        return {
            status: "Profile levels unavailable",
            nearPoc: false,
            aboveValueArea: false,
            belowValueArea: false
        };
    }
    if (ltp > valueAreaHigh) {
        return {
            status: "Above Value Area - Breakout Watch",
            nearPoc: false,
            aboveValueArea: true,
            belowValueArea: false
        };
    }
    if (ltp < valueAreaLow) {
        return {
            status: "Below Value Area - Weak",
            nearPoc: false,
            aboveValueArea: false,
            belowValueArea: true
        };
    }
    if (Math.abs(ltp - poc) <= nearThreshold) {
        return {
            status: "Near POC - Avoid / Choppy",
            nearPoc: true,
            aboveValueArea: false,
            belowValueArea: false
        };
    }
    return {
        status: "Inside Value Area - Wait",
        nearPoc: false,
        aboveValueArea: false,
        belowValueArea: false
    };
}

function optionSuggestion(label, plan, strengthMatches) {
    if (!Number.isFinite(plan.poc)) {
        return `No ${label} profile levels available.`;
    }
    if (plan.nearPoc) {
        return `${label} is near POC ${formatNumber(plan.poc, 2)}. Avoid fresh entry until premium breaks above ${formatNumber(plan.triggerAbove, 2)}.`;
    }
    if (plan.aboveValueArea) {
        return `${label} premium is above value area. Breakout watch only; confirm VWAP and flow before action.`;
    }
    if (plan.belowValueArea) {
        return `${label} premium is below ${formatNumber(plan.weakBelow, 2)} value area support. Treat as weak.`;
    }
    if (strengthMatches) {
        return `${label} side has stronger participation, but wait for breakout above ${formatNumber(plan.triggerAbove, 2)}.`;
    }
    return `${label} acceptance zone is ${formatNumber(plan.poc, 2)}-${formatNumber(plan.triggerAbove, 2)}. Wait for breakout or rejection.`;
}

function flowProxy(option, snapshot, prefix) {
    const tbqTsq = numberValue(option.tbqTsqRatio);
    const bidQty = numberValue(option.bidQty5);
    const askQty = numberValue(option.askQty5);
    const oiChange = numberValue(option.oiChange);
    const depthRatio = bidQty > 0 && askQty > 0 ? bidQty / askQty : null;
    const futureRatio = numberValue(snapshot.future_tbq_tsq_ratio);

    const delta = tbqTsq >= 1.1
        ? {label: "Delta proxy Positive", tone: "good"}
        : tbqTsq <= 0.9
            ? {label: "Delta proxy Negative", tone: "bad"}
            : {label: "Delta proxy Neutral", tone: "neutral"};
    const cvd = depthRatio != null
        ? depthRatio >= 1.1
            ? {label: "CVD proxy Rising", tone: "good"}
            : depthRatio <= 0.9
                ? {label: "CVD proxy Falling", tone: "bad"}
                : {label: "CVD proxy Flat", tone: "neutral"}
        : Number.isFinite(oiChange)
            ? oiChange > 0
                ? {label: "OI Flow Rising", tone: "good"}
                : oiChange < 0
                    ? {label: "OI Flow Falling", tone: "bad"}
                    : {label: "OI Flow Flat", tone: "neutral"}
            : {label: "Flow proxy --", tone: "neutral"};
    const absorption = depthRatio != null
        ? askQty > bidQty * 1.4
            ? {label: "Absorption Risk", tone: "bad"}
            : {label: "Absorption No", tone: "good"}
        : {label: "Absorption N/A", tone: "neutral"};

    if (prefix === "pe" && futureRatio >= 1.1) {
        return {
            delta,
            cvd,
            absorption,
            note: "PE needs bearish future flow confirmation."
        };
    }
    return {delta, cvd, absorption, note: ""};
}

function avoidZoneText(ce, pe) {
    const levels = [ce.poc, pe.poc].filter(Number.isFinite);
    if (!levels.length) {
        return "Avoid fresh trades until profile levels are available.";
    }
    const low = Math.min(...levels);
    const high = Math.max(...levels);
    return `Do not trade near POC ${formatNumber(low, 2)}-${formatNumber(high, 2)}; wait for value-area breakout.`;
}

function formatRatio(value) {
    return Number.isFinite(value) ? `${value.toFixed(2)}x` : "--";
}

function numberValue(value) {
    if (value == null || value === "") {
        return NaN;
    }
    const number = Number(value);
    return Number.isFinite(number) ? number : NaN;
}

function setReadinessBadge(id, value) {
    const element = document.getElementById(id);
    if (!element) {
        return;
    }
    const normalized = String(value || "WAIT").toLowerCase().replace(/\s+/g, "-");
    element.textContent = value || "WAIT";
    element.className = `readiness-badge ${normalized}`;
}

function setFlowPill(id, label, tone) {
    const element = document.getElementById(id);
    if (!element) {
        return;
    }
    element.textContent = label;
    element.className = `flow-pill ${tone || "neutral"}`;
}

function profileLevelsHtml(profile) {
    const levels = visibleProfileLevels(profile.levels || [], profile.pointOfControl);
    const maxVolume = Math.max(...levels.map((level) => Number(level.volume) || 0), 1);
    const poc = Number(profile.pointOfControl);
    const valueAreaLow = Number(profile.valueAreaLow);
    const valueAreaHigh = Number(profile.valueAreaHigh);
    return levels.map((level) => {
        const price = Number(level.price);
        const volume = Number(level.volume) || 0;
        const width = Math.max(2, (volume / maxVolume) * 100);
        const isPoc = Number.isFinite(price) && Number.isFinite(poc) && price === poc;
        const inValueArea = Number.isFinite(price)
            && Number.isFinite(valueAreaLow)
            && Number.isFinite(valueAreaHigh)
            && price >= valueAreaLow
            && price <= valueAreaHigh;
        return `
            <div class="profile-level ${isPoc ? "poc" : ""} ${inValueArea ? "in-value-area" : ""}">
                <span class="profile-price">${formatNumber(level.price, 2)}</span>
                <div class="profile-bar-track">
                    <div class="profile-bar-fill" style="width:${width}%"></div>
                </div>
                <span class="profile-volume">${compact(level.volume)}</span>
            </div>
        `;
    }).join("");
}

function visibleProfileLevels(levels, pointOfControl) {
    const limit = 70;
    if (levels.length <= limit) {
        return levels;
    }
    const poc = Number(pointOfControl);
    const pocIndex = levels.findIndex((level) => Number(level.price) === poc);
    const center = pocIndex >= 0 ? pocIndex : Math.floor(levels.length / 2);
    const half = Math.floor(limit / 2);
    const start = Math.max(0, Math.min(center - half, levels.length - limit));
    return levels.slice(start, start + limit);
}

function renderSignalRows(targetId, rows, compactMode) {
    if (!rows.length) {
        html(targetId, `<tr><td colspan="${compactMode ? 7 : 9}">No trade signals found.</td></tr>`);
        return;
    }

    if (compactMode) {
        html(targetId, rows.map((row) => `
            <tr>
                <td>${formatDateTime(row.signal_time)}</td>
                <td>${escapeHtml(row.strategy_name || "--")}</td>
                <td>${escapeHtml(row.setup_type || "--")}</td>
                <td>${escapeHtml(row.instrument_name || row.instrument_key || "--")}</td>
                <td>${formatNumber(row.entry_price, 2)}</td>
                <td>${resultPill(row.result)}</td>
                <td>${formatNumber(row.pnl ?? row.unrealized_pnl, 2)}</td>
            </tr>
        `).join(""));
        return;
    }

    html(targetId, rows.map((row) => `
        <tr>
            <td>${formatDateTime(row.signal_time)}</td>
            <td>${biasPill(row.direction)}</td>
            <td>${escapeHtml(row.option_type || "--")} ${formatNumber(row.strike, 0)}</td>
            <td>
                <strong>${escapeHtml(row.strategy_name || "--")}</strong><br>
                <span class="muted">${escapeHtml(row.setup_type || "--")}</span>
            </td>
            <td>${formatNumber(row.entry_price, 2)}</td>
            <td>${formatNumber(row.stop_loss, 2)} / ${formatNumber(row.target_1, 2)} / ${formatNumber(row.target_2, 2)}</td>
            <td>
                ${formatNumber(row.last_market_price, 2)}<br>
                <span class="muted">${escapeHtml(row.monitor_status || "--")}</span>
            </td>
            <td>${resultPill(row.result)}</td>
            <td>${formatNumber(row.pnl ?? row.unrealized_pnl, 2)}</td>
        </tr>
    `).join(""));
}

function renderStrategyCards(rows) {
    if (!rows.length) {
        html("strategyCards", `<div class="strategy-card">No strategy signals found for this window.</div>`);
        return;
    }

    html("strategyCards", rows.map((row) => `
        <div class="strategy-card">
            <div class="strategy-card-header">
                <div>
                    <h4>${escapeHtml(row.strategy_name || "--")}</h4>
                    <span class="muted">${escapeHtml(row.setup_type || "--")}</span>
                </div>
                ${resultPill(`${formatNumber(row.win_rate_pct, 1)}% win`)}
            </div>
            <div class="strategy-stats">
                <span class="flag">Trades ${row.trades || 0}</span>
                <span class="flag on">Target ${row.target_hits || 0}</span>
                <span class="flag off">Stop ${row.stop_hits || 0}</span>
                <span class="flag">Open ${row.open_trades || 0}</span>
                <span class="flag">P&L ${formatNumber(row.pnl_points, 2)}</span>
                <span class="flag">Conf ${formatNumber(row.avg_confidence, 1)}</span>
            </div>
        </div>
    `).join(""));
}

function renderRejections(rows) {
    if (!rows.length) {
        html("rejectionRows", `<tr><td colspan="4">No strategy rejections found.</td></tr>`);
        return;
    }

    html("rejectionRows", rows.map((row) => `
        <tr>
            <td>
                <strong>${escapeHtml(row.strategy_name || "--")}</strong><br>
                <span class="muted">${escapeHtml(row.setup_type || "--")}</span>
            </td>
            <td>${biasPill(row.direction)}</td>
            <td>${row.rejections || 0}</td>
            <td>${formatNumber(row.avg_score, 1)} / ${formatNumber(row.avg_required_score, 1)}</td>
        </tr>
    `).join(""));
}

function renderStreamer(data) {
    const started = Boolean(data.streamerStarted);
    const sessionOpen = Boolean(data.tradingSessionOpen);
    setStreamerStatus(started, sessionOpen);
    text("sessionWindow", data.tradingWindow || "--");
    setBadge("tradingSessionBadge", sessionOpen ? "Open" : "Closed", sessionOpen ? "good" : "neutral");
    setBadge("streamerBadge", started ? "Started" : "Stopped", started ? "good" : "bad");

    const details = [
        ["Subscriptions", (data.subscriptions || []).length],
        ["Metadata Keys", (data.metadataKeys || []).length],
        ["Latest Tick Keys", (data.latestTickKeys || []).length],
        ["Future Key", data.registeredFutureInstrumentKey || "--"],
        ["Raw Queue", data.rawTickQueueSize ?? "--"],
        ["Raw Accepted", compact(data.rawTickAccepted)],
        ["Raw Dropped", compact(data.rawTickDropped)]
    ];
    html("streamerDetails", details.map(([label, value]) => detailBlock(label, value)).join(""));

    const ticks = data.latestTicks || [];
    if (!ticks.length) {
        html("tickRows", `<tr><td colspan="4">No latest ticks available.</td></tr>`);
        return;
    }
    html("tickRows", ticks.map((tick) => `
        <tr>
            <td>
                <strong>${escapeHtml(tick.instrumentName || tick.instrumentKey || "--")}</strong><br>
                <span class="muted">${escapeHtml(tick.instrumentKey || "--")}</span>
            </td>
            <td>${escapeHtml(tick.type || "--")}${tick.optionType ? ` / ${escapeHtml(tick.optionType)}` : ""}</td>
            <td>${formatNumber(tick.ltp, 2)}</td>
            <td>${tick.receivedAgeSeconds == null ? "--" : `${tick.receivedAgeSeconds}s`}</td>
        </tr>
    `).join(""));
}

function renderSettings(data) {
    const market = data.market || {};
    const strategies = data.strategies || {};
    const telegram = data.telegram || {};
    html("settingsCards", `
        <div class="settings-card">
            <h4>Market</h4>
            <div class="settings-flags">
                <span class="flag">Symbol ${escapeHtml(market.symbol || "--")}</span>
                <span class="flag">Zone ${escapeHtml(String(market.zoneId || "--"))}</span>
                ${flag("Auto streamer", market.autoStartStreamer)}
                ${flag("Option capture", market.optionDataCaptureEnabled)}
                ${flag("5s candles", market.fiveSecondCandleEnabled)}
                ${flag("Raw ticks", market.rawTickStorageEnabled)}
            </div>
        </div>
        <div class="settings-card">
            <h4>Strategies</h4>
            <div class="settings-flags">
                ${Object.entries(strategies).map(([key, value]) => typeof value === "boolean" ? flag(labelize(key), value) : `<span class="flag">${escapeHtml(labelize(key))} ${escapeHtml(String(value))}</span>`).join("")}
            </div>
        </div>
        <div class="settings-card">
            <h4>Telegram</h4>
            <div class="settings-flags">
                ${flag("Enabled", telegram.enabled)}
                ${flag("Configured", telegram.configured)}
                <span class="flag">Qty ${telegram.quantity || "--"}</span>
                <span class="flag">${escapeHtml(telegram.dailyReportCron || "--")}</span>
            </div>
        </div>
    `);
}

function drawMarketChart(items) {
    const canvas = document.getElementById("marketChart");
    if (!canvas) {
        return;
    }
    const rect = canvas.getBoundingClientRect();
    const dpr = window.devicePixelRatio || 1;
    canvas.width = Math.max(1, Math.floor(rect.width * dpr));
    canvas.height = Math.max(1, Math.floor(280 * dpr));
    const ctx = canvas.getContext("2d");
    ctx.scale(dpr, dpr);
    ctx.clearRect(0, 0, rect.width, 280);

    const closePoints = items.map((item) => Number(item.future_close)).filter(Number.isFinite);
    const vwapPoints = items.map((item) => Number(item.future_session_vwap)).filter(Number.isFinite);
    const all = closePoints.concat(vwapPoints);

    if (items.length < 2 || !all.length) {
        ctx.fillStyle = "#32484d";
        ctx.font = "700 15px Aptos, Trebuchet MS, sans-serif";
        ctx.fillText("Not enough market data to draw the chart.", 20, 48);
        return;
    }

    const width = rect.width;
    const height = 280;
    const pad = {top: 18, right: 18, bottom: 30, left: 46};
    const min = Math.min(...all);
    const max = Math.max(...all);
    const range = Math.max(max - min, 1);

    ctx.strokeStyle = "rgba(16,32,38,0.12)";
    ctx.lineWidth = 1;
    for (let i = 0; i < 4; i += 1) {
        const y = pad.top + ((height - pad.top - pad.bottom) / 3) * i;
        ctx.beginPath();
        ctx.moveTo(pad.left, y);
        ctx.lineTo(width - pad.right, y);
        ctx.stroke();
    }

    drawLine(ctx, items, "future_session_vwap", "#356f9f", min, range, width, height, pad, 2);
    drawLine(ctx, items, "future_close", "#0d7f79", min, range, width, height, pad, 3);

    ctx.fillStyle = "#102026";
    ctx.font = "800 12px Aptos, Trebuchet MS, sans-serif";
    ctx.fillText(`High ${formatNumber(max, 2)}`, pad.left, 14);
    ctx.fillText(`Low ${formatNumber(min, 2)}`, pad.left, height - 8);

    ctx.fillStyle = "#0d7f79";
    ctx.fillText("Future", width - 138, 18);
    ctx.fillStyle = "#356f9f";
    ctx.fillText("Session VWAP", width - 88, 18);
}

function drawLine(ctx, items, key, color, min, range, width, height, pad, lineWidth) {
    const plotWidth = width - pad.left - pad.right;
    const plotHeight = height - pad.top - pad.bottom;
    let started = false;
    ctx.beginPath();
    items.forEach((item, index) => {
        const value = Number(item[key]);
        if (!Number.isFinite(value)) {
            return;
        }
        const x = pad.left + (plotWidth * index) / Math.max(items.length - 1, 1);
        const y = pad.top + plotHeight - ((value - min) / range) * plotHeight;
        if (!started) {
            ctx.moveTo(x, y);
            started = true;
            return;
        }
        ctx.lineTo(x, y);
    });
    ctx.strokeStyle = color;
    ctx.lineWidth = lineWidth;
    ctx.lineJoin = "round";
    ctx.lineCap = "round";
    ctx.stroke();
}

function setApiStatus(status, label) {
    const dot = document.getElementById("apiDot");
    dot.className = `status-dot ${status === "good" ? "good" : status === "bad" ? "bad" : ""}`;
    text("apiState", label);
}

function setStreamerStatus(started, sessionOpen) {
    const dot = document.getElementById("streamerDot");
    dot.className = `status-dot ${started ? "good" : sessionOpen ? "bad" : ""}`;
    text("streamerState", started ? "Streamer connected" : sessionOpen ? "Streamer stopped during session" : "Streamer idle");
}

function setBadge(id, label, tone) {
    const element = document.getElementById(id);
    element.textContent = label;
    element.className = `mini-pill ${tone || "neutral"}`;
}

function resultPill(result) {
    const value = result || "--";
    const className = value.startsWith("TARGET") ? "target" : value.startsWith("STOP") ? "stop" : value === "OPEN" ? "open" : "other";
    return `<span class="result-pill ${className}">${escapeHtml(value)}</span>`;
}

function biasPill(value) {
    const normalized = String(value || "NEUTRAL").toLowerCase();
    const className = normalized.includes("bull") ? "bullish" : normalized.includes("bear") ? "bearish" : "neutral";
    return `<span class="bias-pill ${className}">${escapeHtml(value || "--")}</span>`;
}

function detailBlock(label, value) {
    return `<div><span>${escapeHtml(label)}</span><strong>${escapeHtml(value == null || value === "" ? "--" : String(value))}</strong></div>`;
}

function flag(label, value) {
    return `<span class="flag ${value ? "on" : "off"}">${escapeHtml(label)} ${value ? "on" : "off"}</span>`;
}

function labelize(value) {
    return value
        .replace(/([A-Z])/g, " $1")
        .replace(/^./, (char) => char.toUpperCase())
        .trim();
}

function unique(values) {
    return Array.from(new Set(values.filter(Boolean)));
}

function formatNumber(value, digits) {
    if (value == null || value === "") {
        return "--";
    }
    const number = Number(value);
    if (!Number.isFinite(number)) {
        return "--";
    }
    return new Intl.NumberFormat("en-IN", {
        minimumFractionDigits: digits,
        maximumFractionDigits: digits
    }).format(number);
}

function formatPercent(value) {
    if (value == null || value === "") {
        return "--";
    }
    return `${formatNumber(value, 2)}%`;
}

function compact(value) {
    if (value == null || value === "") {
        return "--";
    }
    const number = Number(value);
    if (!Number.isFinite(number)) {
        return "--";
    }
    return new Intl.NumberFormat("en-IN", {
        notation: "compact",
        maximumFractionDigits: 1
    }).format(number);
}

function formatDateTime(value) {
    if (!value) {
        return "--";
    }
    const date = value instanceof Date ? value : new Date(value);
    if (Number.isNaN(date.getTime())) {
        return "--";
    }
    return new Intl.DateTimeFormat("en-IN", {
        timeZone: INDIA_TZ,
        month: "short",
        day: "2-digit",
        hour: "2-digit",
        minute: "2-digit",
        second: "2-digit",
        hour12: false
    }).format(date);
}

function formatTime(value) {
    return new Intl.DateTimeFormat("en-IN", {
        timeZone: INDIA_TZ,
        hour: "2-digit",
        minute: "2-digit",
        second: "2-digit",
        hour12: false
    }).format(value);
}

function text(id, value) {
    const element = document.getElementById(id);
    if (element) {
        element.textContent = value == null || value === "" ? "--" : value;
    }
}

function html(id, value) {
    const element = document.getElementById(id);
    if (element) {
        element.innerHTML = value;
    }
}

function setVisible(id, visible) {
    const element = document.getElementById(id);
    if (element) {
        element.classList.toggle("hidden", !visible);
    }
}

function escapeHtml(value) {
    return String(value)
        .replace(/&/g, "&amp;")
        .replace(/</g, "&lt;")
        .replace(/>/g, "&gt;")
        .replace(/"/g, "&quot;")
        .replace(/'/g, "&#039;");
}

function showToast(message) {
    const toast = document.getElementById("toast");
    toast.textContent = message;
    toast.classList.add("show");
    window.clearTimeout(showToast.timer);
    showToast.timer = window.setTimeout(() => toast.classList.remove("show"), 3000);
}
