# Provider and risk notes

- Binance endpoints are public spot market-data endpoints. The app makes read-only requests to kline endpoints and has no order placement code.
- Twelve Data requires a personal API key for normal data access. The app does not bundle a provider key.
- A Twelve Data batch request still consumes credits per symbol. The app's ten-symbol batch requires a plan with sufficient per-minute and daily quotas for the intended polling duration.
- FX candle-pressure is a proxy derived from candle bodies/close location. It is not real centralized order flow, since spot FX has no single consolidated exchange tape.
- Crypto taker-buy base volume is a per-candle taker-buy measure from Binance spot, not a full order-book imbalance model.
- A confidence/confluence score is not a win-rate estimate. No historical statistical validation has been performed.
- Market-data feed, broker CFD quote, spread, swaps, slippage and execution can differ. No trade is sent by this app.
