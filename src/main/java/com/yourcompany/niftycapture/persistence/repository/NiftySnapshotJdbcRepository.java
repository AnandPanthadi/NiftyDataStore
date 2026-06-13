package com.yourcompany.niftycapture.persistence.repository;

import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionChainSnapshot;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;

@Repository
public class NiftySnapshotJdbcRepository {

    private static final String UPSERT_SQL = """
            INSERT INTO nifty_1m_market_snapshot (
                time, symbol, expiry_date, option_expiry_date, atm_strike,
                spot_open, spot_high, spot_low, spot_close, spot_ema_20, spot_ema_50, spot_ema_200, spot_rsi, spot_trend,
                future_ema_200, ce_ema_200, pe_ema_200,
                future_instrument_key, future_instrument_name, future_open, future_high, future_low, future_close, future_volume, future_vwap,
                future_session_vwap, future_vwap_slope, future_atp, future_oi, future_oi_change, future_spread_pct, future_tbq, future_tsq,
                future_tbq_tsq_ratio, future_bid_qty_5, future_ask_qty_5, future_bid_qty_30, future_ask_qty_30,
                future_orderflow_bias,
                ce_instrument_key, ce_instrument_name, ce_open, ce_high, ce_low, ce_close, ce_volume, ce_vwap, ce_session_vwap, ce_vwap_slope, ce_oi,
                ce_oi_change, ce_iv, ce_delta, ce_gamma, ce_theta, ce_bid, ce_ask, ce_spread_pct, ce_tbq, ce_tsq, ce_tbq_tsq_ratio,
                pe_instrument_key, pe_instrument_name, pe_open, pe_high, pe_low, pe_close, pe_volume, pe_vwap, pe_session_vwap, pe_vwap_slope, pe_oi,
                pe_oi_change, pe_iv, pe_delta, pe_gamma, pe_theta, pe_bid, pe_ask, pe_spread_pct, pe_tbq, pe_tsq, pe_tbq_tsq_ratio,
                total_ce_oi, total_pe_oi, pcr_oi, total_ce_volume, total_pe_volume, pcr_volume, ce_oi_change_total,
                pe_oi_change_total, nearest_call_wall, nearest_put_wall, call_wall_distance, put_wall_distance, max_pain,
                market_regime, volatility_regime, vwap_bias, oi_bias, option_premium_bias, liquidity_bias, final_direction_bias,
                bullish_score, bearish_score, no_trade_reason
            ) VALUES (
                :time, :symbol, :expiryDate, :optionExpiryDate, :atmStrike,
                :spotOpen, :spotHigh, :spotLow, :spotClose, :spotEma20, :spotEma50, :spotEma200, :spotRsi, :spotTrend,
                :futureEma200, :ceEma200, :peEma200,
                :futureInstrumentKey, :futureInstrumentName, :futureOpen, :futureHigh, :futureLow, :futureClose, :futureVolume, :futureVwap,
                :futureSessionVwap, :futureVwapSlope, :futureAtp, :futureOi, :futureOiChange, :futureSpreadPct, :futureTbq, :futureTsq,
                :futureTbqTsqRatio, :futureBidQty5, :futureAskQty5, :futureBidQty30, :futureAskQty30,
                :futureOrderflowBias,
                :ceInstrumentKey, :ceInstrumentName, :ceOpen, :ceHigh, :ceLow, :ceClose, :ceVolume, :ceVwap, :ceSessionVwap, :ceVwapSlope, :ceOi,
                :ceOiChange, :ceIv, :ceDelta, :ceGamma, :ceTheta, :ceBid, :ceAsk, :ceSpreadPct, :ceTbq, :ceTsq, :ceTbqTsqRatio,
                :peInstrumentKey, :peInstrumentName, :peOpen, :peHigh, :peLow, :peClose, :peVolume, :peVwap, :peSessionVwap, :peVwapSlope, :peOi,
                :peOiChange, :peIv, :peDelta, :peGamma, :peTheta, :peBid, :peAsk, :peSpreadPct, :peTbq, :peTsq, :peTbqTsqRatio,
                :totalCeOi, :totalPeOi, :pcrOi, :totalCeVolume, :totalPeVolume, :pcrVolume, :ceOiChangeTotal,
                :peOiChangeTotal, :nearestCallWall, :nearestPutWall, :callWallDistance, :putWallDistance, :maxPain,
                :marketRegime, :volatilityRegime, :vwapBias, :oiBias, :optionPremiumBias, :liquidityBias, :finalDirectionBias,
                :bullishScore, :bearishScore, :noTradeReason
            )
            ON CONFLICT (time, symbol) DO UPDATE SET
                atm_strike = EXCLUDED.atm_strike,
                expiry_date = EXCLUDED.expiry_date,
                option_expiry_date = EXCLUDED.option_expiry_date,
                spot_close = EXCLUDED.spot_close,
                spot_open = EXCLUDED.spot_open,
                spot_high = EXCLUDED.spot_high,
                spot_low = EXCLUDED.spot_low,
                spot_ema_20 = EXCLUDED.spot_ema_20,
                spot_ema_50 = EXCLUDED.spot_ema_50,
                spot_ema_200 = EXCLUDED.spot_ema_200,
                spot_rsi = EXCLUDED.spot_rsi,
                spot_trend = EXCLUDED.spot_trend,
                future_ema_200 = EXCLUDED.future_ema_200,
                ce_ema_200 = EXCLUDED.ce_ema_200,
                pe_ema_200 = EXCLUDED.pe_ema_200,
                future_instrument_key = EXCLUDED.future_instrument_key,
                future_close = EXCLUDED.future_close,
                future_instrument_name = EXCLUDED.future_instrument_name,
                future_open = EXCLUDED.future_open,
                future_high = EXCLUDED.future_high,
                future_low = EXCLUDED.future_low,
                future_volume = EXCLUDED.future_volume,
                future_vwap = EXCLUDED.future_vwap,
                future_session_vwap = EXCLUDED.future_session_vwap,
                future_vwap_slope = EXCLUDED.future_vwap_slope,
                future_atp = EXCLUDED.future_atp,
                future_oi = EXCLUDED.future_oi,
                future_oi_change = EXCLUDED.future_oi_change,
                future_spread_pct = EXCLUDED.future_spread_pct,
                future_tbq = EXCLUDED.future_tbq,
                future_tsq = EXCLUDED.future_tsq,
                future_tbq_tsq_ratio = EXCLUDED.future_tbq_tsq_ratio,
                future_bid_qty_5 = EXCLUDED.future_bid_qty_5,
                future_ask_qty_5 = EXCLUDED.future_ask_qty_5,
                future_bid_qty_30 = EXCLUDED.future_bid_qty_30,
                future_ask_qty_30 = EXCLUDED.future_ask_qty_30,
                ce_instrument_key = EXCLUDED.ce_instrument_key,
                ce_close = EXCLUDED.ce_close,
                ce_instrument_name = EXCLUDED.ce_instrument_name,
                ce_open = EXCLUDED.ce_open,
                ce_high = EXCLUDED.ce_high,
                ce_low = EXCLUDED.ce_low,
                ce_volume = EXCLUDED.ce_volume,
                ce_vwap = EXCLUDED.ce_vwap,
                ce_session_vwap = EXCLUDED.ce_session_vwap,
                ce_vwap_slope = EXCLUDED.ce_vwap_slope,
                ce_oi = EXCLUDED.ce_oi,
                ce_oi_change = EXCLUDED.ce_oi_change,
                ce_iv = EXCLUDED.ce_iv,
                ce_delta = EXCLUDED.ce_delta,
                ce_gamma = EXCLUDED.ce_gamma,
                ce_theta = EXCLUDED.ce_theta,
                ce_bid = EXCLUDED.ce_bid,
                ce_ask = EXCLUDED.ce_ask,
                ce_spread_pct = EXCLUDED.ce_spread_pct,
                ce_tbq = EXCLUDED.ce_tbq,
                ce_tsq = EXCLUDED.ce_tsq,
                ce_tbq_tsq_ratio = EXCLUDED.ce_tbq_tsq_ratio,
                pe_instrument_key = EXCLUDED.pe_instrument_key,
                pe_close = EXCLUDED.pe_close,
                pe_instrument_name = EXCLUDED.pe_instrument_name,
                pe_open = EXCLUDED.pe_open,
                pe_high = EXCLUDED.pe_high,
                pe_low = EXCLUDED.pe_low,
                pe_volume = EXCLUDED.pe_volume,
                pe_vwap = EXCLUDED.pe_vwap,
                pe_session_vwap = EXCLUDED.pe_session_vwap,
                pe_vwap_slope = EXCLUDED.pe_vwap_slope,
                pe_oi = EXCLUDED.pe_oi,
                pe_oi_change = EXCLUDED.pe_oi_change,
                pe_iv = EXCLUDED.pe_iv,
                pe_delta = EXCLUDED.pe_delta,
                pe_gamma = EXCLUDED.pe_gamma,
                pe_theta = EXCLUDED.pe_theta,
                pe_bid = EXCLUDED.pe_bid,
                pe_ask = EXCLUDED.pe_ask,
                pe_spread_pct = EXCLUDED.pe_spread_pct,
                pe_tbq = EXCLUDED.pe_tbq,
                pe_tsq = EXCLUDED.pe_tsq,
                pe_tbq_tsq_ratio = EXCLUDED.pe_tbq_tsq_ratio,
                total_ce_oi = EXCLUDED.total_ce_oi,
                total_pe_oi = EXCLUDED.total_pe_oi,
                pcr_oi = EXCLUDED.pcr_oi,
                total_ce_volume = EXCLUDED.total_ce_volume,
                total_pe_volume = EXCLUDED.total_pe_volume,
                pcr_volume = EXCLUDED.pcr_volume,
                ce_oi_change_total = EXCLUDED.ce_oi_change_total,
                pe_oi_change_total = EXCLUDED.pe_oi_change_total,
                nearest_call_wall = EXCLUDED.nearest_call_wall,
                nearest_put_wall = EXCLUDED.nearest_put_wall,
                call_wall_distance = EXCLUDED.call_wall_distance,
                put_wall_distance = EXCLUDED.put_wall_distance,
                max_pain = EXCLUDED.max_pain,
                market_regime = EXCLUDED.market_regime,
                future_orderflow_bias = EXCLUDED.future_orderflow_bias,
                volatility_regime = EXCLUDED.volatility_regime,
                vwap_bias = EXCLUDED.vwap_bias,
                oi_bias = EXCLUDED.oi_bias,
                option_premium_bias = EXCLUDED.option_premium_bias,
                liquidity_bias = EXCLUDED.liquidity_bias,
                final_direction_bias = EXCLUDED.final_direction_bias,
                bullish_score = EXCLUDED.bullish_score,
                bearish_score = EXCLUDED.bearish_score,
                no_trade_reason = EXCLUDED.no_trade_reason
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public NiftySnapshotJdbcRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void upsert(NiftyMarketSnapshot snapshot) {
        jdbcTemplate.update(UPSERT_SQL, parameters(snapshot));
    }

    private MapSqlParameterSource parameters(NiftyMarketSnapshot s) {
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("time", timestamp(s.time()))
                .addValue("symbol", s.symbol())
                .addValue("expiryDate", date(s.expiryDate()))
                .addValue("optionExpiryDate", date(s.optionExpiryDate()))
                .addValue("atmStrike", s.atmStrike())
                .addValue("spotEma20", s.spotEma20())
                .addValue("spotEma50", s.spotEma50())
                .addValue("spotEma200", s.spotEma200())
                .addValue("spotRsi", s.spotRsi())
                .addValue("spotTrend", s.spotTrend())
                .addValue("futureEma200", s.futureEma200())
                .addValue("ceEma200", s.ceEma200())
                .addValue("peEma200", s.peEma200())
                .addValue("futureVwapSlope", s.futureVwapSlope())
                .addValue("ceVwapSlope", s.ceVwapSlope())
                .addValue("peVwapSlope", s.peVwapSlope())
                .addValue("futureSessionVwap", s.futureSessionVwap())
                .addValue("ceSessionVwap", s.ceSessionVwap())
                .addValue("peSessionVwap", s.peSessionVwap())
                .addValue("marketRegime", name(s.marketRegime()))
                .addValue("futureOrderflowBias", name(s.futureOrderflowBias()))
                .addValue("volatilityRegime", s.volatilityRegime())
                .addValue("vwapBias", name(s.vwapBias()))
                .addValue("oiBias", name(s.oiBias()))
                .addValue("optionPremiumBias", name(s.optionPremiumBias()))
                .addValue("liquidityBias", name(s.liquidityBias()))
                .addValue("finalDirectionBias", name(s.finalDirectionBias()))
                .addValue("bullishScore", s.bullishScore())
                .addValue("bearishScore", s.bearishScore())
                .addValue("noTradeReason", s.noTradeReason());
        addCandle(p, "spot", s.spot());
        addCandle(p, "future", s.future());
        addCandle(p, "ce", s.ce());
        addCandle(p, "pe", s.pe());
        addOptionChain(p, s.optionChain());
        return p;
    }

    private static void addCandle(MapSqlParameterSource p, String prefix, Candle1m c) {
        p.addValue(prefix + "InstrumentKey", c == null ? null : c.instrumentKey());
        p.addValue(prefix + "InstrumentName", c == null ? null : c.instrumentName());
        p.addValue(prefix + "Open", c == null ? null : c.open());
        p.addValue(prefix + "High", c == null ? null : c.high());
        p.addValue(prefix + "Low", c == null ? null : c.low());
        p.addValue(prefix + "Close", c == null ? null : c.close());
        p.addValue(prefix + "Volume", c == null ? null : c.volume());
        p.addValue(prefix + "Vwap", c == null ? null : c.vwap());
        p.addValue(prefix + "Atp", c == null ? null : c.atp());
        p.addValue(prefix + "Oi", c == null ? null : c.oi());
        p.addValue(prefix + "OiChange", c == null ? null : c.oiChange());
        p.addValue(prefix + "SpreadPct", c == null ? null : c.spreadPct());
        p.addValue(prefix + "Tbq", c == null ? null : c.tbq());
        p.addValue(prefix + "Tsq", c == null ? null : c.tsq());
        p.addValue(prefix + "TbqTsqRatio", c == null ? null : c.tbqTsqRatio());
        p.addValue(prefix + "BidQty5", c == null ? null : c.bidQty5());
        p.addValue(prefix + "AskQty5", c == null ? null : c.askQty5());
        p.addValue(prefix + "BidQty30", c == null ? null : c.bidQty30());
        p.addValue(prefix + "AskQty30", c == null ? null : c.askQty30());
        p.addValue(prefix + "Iv", c == null ? null : c.iv());
        p.addValue(prefix + "Delta", c == null ? null : c.delta());
        p.addValue(prefix + "Gamma", c == null ? null : c.gamma());
        p.addValue(prefix + "Theta", c == null ? null : c.theta());
        p.addValue(prefix + "Bid", c == null ? null : c.bid());
        p.addValue(prefix + "Ask", c == null ? null : c.ask());
    }

    private static void addOptionChain(MapSqlParameterSource p, OptionChainSnapshot o) {
        p.addValue("totalCeOi", o == null ? null : o.totalCeOi());
        p.addValue("totalPeOi", o == null ? null : o.totalPeOi());
        p.addValue("pcrOi", o == null ? null : o.pcrOi());
        p.addValue("totalCeVolume", o == null ? null : o.totalCeVolume());
        p.addValue("totalPeVolume", o == null ? null : o.totalPeVolume());
        p.addValue("pcrVolume", o == null ? null : o.pcrVolume());
        p.addValue("ceOiChangeTotal", o == null ? null : o.ceOiChangeTotal());
        p.addValue("peOiChangeTotal", o == null ? null : o.peOiChangeTotal());
        p.addValue("nearestCallWall", o == null ? null : o.nearestCallWall());
        p.addValue("nearestPutWall", o == null ? null : o.nearestPutWall());
        p.addValue("callWallDistance", o == null ? null : o.callWallDistance());
        p.addValue("putWallDistance", o == null ? null : o.putWallDistance());
        p.addValue("maxPain", o == null ? null : o.maxPain());
    }

    private static String name(Enum<?> input) {
        return input == null ? null : input.name();
    }

    private static Timestamp timestamp(Instant input) {
        return input == null ? null : Timestamp.from(input);
    }

    private static Date date(LocalDate input) {
        return input == null ? null : Date.valueOf(input);
    }
}
