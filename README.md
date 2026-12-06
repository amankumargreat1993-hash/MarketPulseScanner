# MarketPulse Scanner — Android source project

A native Android five-minute market scanner with sound/vibration notifications. It is designed for personal sideloading and testing. It is **not** an MT5 trading terminal or an automated order-execution system.

## Important: what is and is not included

- This archive contains the Android source project. It is **not a compiled APK**.
- The build environment used to prepare this archive did not contain Android SDK/Gradle build tools and could not download them, so a signed/installable APK could not be generated or tested here.
- You can build a debug APK on an Android phone with a compatible on-device IDE such as CodeAssist, or build it with Android Studio on a computer.
- The pure Java strategy classes were compiled and smoke-tested separately. Android framework integration and device notification behavior still need an actual Android build/device test.

## Data sources

### Crypto

The app requests public 5-minute Binance **spot** candles for:

`BTCUSDT, ETHUSDT, BNBUSDT, SOLUSDT, XRPUSDT, DOGEUSDT, ADAUSDT, LINKUSDT, AVAXUSDT, LTCUSDT`

No Binance account or API key is used. These are USDT spot candles, not your MT5 broker's BTCUSD/ETHUSD CFD prices. Public market data may be unavailable in some regions or during provider outages.

### Forex and gold

The app requests a Twelve Data 5-minute batch for:

`EUR/USD, GBP/USD, USD/JPY, USD/CHF, USD/CAD, AUD/USD, NZD/USD, EUR/JPY, GBP/JPY, XAU/USD`

You must obtain your own Twelve Data API key and enter it in the app. Coverage, real-time/delayed status, symbol availability and limits depend on your Twelve Data plan.

The batch uses one credit per symbol. Ten markets on every five-minute scan for a full day would use approximately 2,880 credits/day (10 symbols × 288 scans). The free Basic quota is 800/day, so it is not sufficient for this full-day configuration. The app will show API errors/feeds unavailable when the provider rejects requests or the quota is reached. See Twelve Data's current plan and API-credit documentation before relying on continuous use.

## MT5 symbol mapping — important limitation

The mapping field only changes the **displayed broker-symbol label**. It does not connect to MetaTrader 5, read your broker's bid/ask, confirm that a symbol exists in your MT5 Market Watch, or place trades.

Example mapping:

```text
BTCUSDT=BTCUSD.a; ETHUSDT=ETHUSD.a; XAU/USD=XAUUSD.a; EUR/USD=EURUSD.a
```

Replace each right-hand value with the exact symbol used by your broker. A mapped label is not proof that the symbol is available. Entries/SL/TP are calculated from the external feed, so compare the current broker quote and spread before considering a trade.

## Strategy logic

All calculations use completed 5-minute candles only. The scanner looks for:

1. A recent sell-side or buy-side liquidity sweep that closes back through the swept swing.
2. A directional close through the opposing local swing (market-structure shift).
3. Displacement on the break candle.
4. A recent order block and/or fair-value gap.
5. A subsequent retest of the selected POI.
6. Directional flow confirmation. Binance uses taker-buy volume; Twelve Data FX/gold uses a three-candle pressure proxy, not centralized order-book flow.
7. At least 1.5R to the nearest detected opposing swing-liquidity target.

Only scores strictly above 85 trigger an alert. The 0–100 value is a **rule-based confluence score**, not a statistically calibrated win probability. It does not imply an 85% or higher chance of winning. The model has not been backtested or calibrated against a representative broker feed.

## Sound and background operation

- Tap **START SCANNER**. It scans immediately and then schedules another scan every 5 minutes while the foreground service remains alive.
- It shows a persistent notification and uses a partial wake lock while scanning is enabled. This can noticeably increase battery use. Stop the scanner when finished.
- Android notification permission must be allowed for signal notifications. The signal notification channel must have sound enabled, the phone volume must be audible, and Do Not Disturb must permit it.
- Motorola battery management may still stop background work. On the phone, set the app battery use to **Unrestricted** and keep notifications enabled. There is no guarantee of uninterrupted operation if the OS, user, battery saver or manufacturer stops the service.
- The service is started by the user from the visible app. It is not configured to auto-start after reboot.

The app targets SDK 34 while compiling against SDK 35. Android 15 applies a six-hour-per-24-hour limit to `dataSync` foreground services for apps targeting API 35 or higher. This project is configured for personal sideload testing below that target threshold; it is not prepared for Play Store distribution and may need a different server/notification architecture for a Play-compliant release.

## Build on your Android phone

One option is **CodeAssist — Android IDE**. Its current Play Store listing says it can import existing Gradle projects and build/sign APKs directly on the phone. Availability and its exact project-import UI can change.

1. Download and extract `MarketPulseScannerAndroid.zip` to internal storage.
2. Install CodeAssist from the [Google Play listing](https://play.google.com/store/apps/details?id=com.tyron.code).
3. In CodeAssist, use its **Import existing Gradle project** flow and select the extracted `MarketPulseScannerAndroid` folder.
4. Select the `app` module and choose a debug build / Build APK action.
5. Install the debug APK when the IDE offers the install action, or open the produced APK and allow installation from that source.
6. Launch **MarketPulse Scanner**, allow notifications, add the Twelve Data API key if forex/gold scanning is required, save settings, then tap **START SCANNER**.

If the on-device IDE reports an unsupported project configuration, use Android Studio with JDK 17, Android SDK Platform 35 and Android Gradle Plugin 8.6.1 / Gradle 8.7. Open this folder as a project and build the `app` debug APK.

## First-run checklist

- Add a valid Twelve Data API key for forex/gold. Without it, the app scans crypto only.
- Check the provider summary and confirm candles are fresh.
- Set symbol mappings to your broker's exact MT5 names.
- Test the notification sound.
- Run in demo/paper mode first. Compare the displayed external-feed quote with the MT5 broker quote; do not assume price parity.
- Do not allow the app's score alone to make a live trading decision.

## Privacy

The Twelve Data API key is stored in the app's private SharedPreferences and sent to Twelve Data over HTTPS when fetching candles. The app does not collect account login credentials, MT5 passwords, or exchange trading keys. Do not share your API key or this app's app-data backup with others.
