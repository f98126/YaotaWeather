# 宇帆天气 · YaotaWeather

一个纯 Java、无第三方 SDK 的 Android 天气 App：实况大卡带雨丝/雪花动画、24 小时分级色带图、15 天列表与曲线双视图、未来 40 日趋势，外加 4×2 / 2×2 / 4×1 三块桌面小组件。

界面按「华为/荣耀天气」的版式重排，数据来源可切换，代码全部开源，方便自己改配色、改数据源。

> 个人练手项目，仅供学习交流。天气数据来自公开接口，与数据提供方无任何关系，也不保证接口长期可用。

---

## 功能

| 模块 | 说明 |
| --- | --- |
| 实况大卡 | 大号温度、天气文字、图标、体感/风力/湿度/气压四格；下雨下雪时卡片内飘雨丝/雪花（真动画，自绘 View） |
| 24 小时预报 | 温度面积曲线（竖向渐变到白）、天气图标、降水概率、空气色带、风力条，点按切换小时；右上「更多 ›」可展开到 48 小时（标题与列宽同步变化） |
| 今天 / 明天 | 双卡，带空气质量徽章 |
| 15 天预报 | 默认 7 天，一键展开 15 天；每行「白天 / 夜间」两列图标 + 文字；可切列表 / 曲线两种视图 |
| 未来 40 日 | 升温次数、降水天数、温度区间，点「查看详情」看趋势曲线 |
| 日月与生活指数 | 日出日落、月相、农历、宜忌、生活指数九宫格 |
| 桌面小组件 | 4×2 / 2×2 / 4×1 三款，最近 5 小时天气条 + 温度曲线，5 分钟心跳刷新 |
| 天气设置 | 数据源切换、雨滴速度 30%~160%、组件背景透明度 30%~100%、通知栏常驻天气 |
| 定位 / 城市 | 自动定位到区县街道，也可手动从内置城市表里选 |

## 截图

真机截图（韶关，小雨天，2026-12-16）：

| 首页 | 24 小时 + 16 天 |
| --- | --- |
| ![首页](docs/screenshots/01-home.png) | ![24小时与16天](docs/screenshots/02-forecast.png) |

| 未来 40 日 / 日月 / 生活指数 | 天气设置 | 桌面组件 |
| --- | --- | --- |
| ![扩展卡片](docs/screenshots/03-extras.png) | ![设置](docs/screenshots/settings.png) | ![组件](docs/screenshots/widget_4x2.png) |

## 数据来源

三种数据源，设置里可切换：

- **Open-Meteo**（默认）：免 key，逐小时 + 逐天 + 空气质量，覆盖最全
- **中国天气网**：免 key，实况 + 生活指数 + 5 天；逐小时用 Open-Meteo 补，第 6 天以后的风级也用 Open-Meteo 回填
- **和风天气**：需要自己申请 key（免费开发版够用），逐小时 + 7 天 + 空气

这些都是各家的公开接口，**没有官方授权**，随时可能变更或限制频率。想长期用请自己申请正规 API key 并替换 `WeatherApi.java` 里的实现。

## 编译

环境：JDK 17、Android SDK（compileSdk 34）、Gradle 8.7 / AGP 8.1.0。

```bash
git clone https://github.com/f98126/YaotaWeather.git
cd YaotaWeather
# 在根目录新建 local.properties，写上自己的 SDK 路径
# sdk.dir=/path/to/Android/Sdk
./gradlew assembleDebug
```

产物：`app/build/outputs/apk/debug/YaotaWeather_debug.apk`

想打正式包，在工程根目录放 `keystore.properties`（已被 `.gitignore` 排除）和对应 keystore：

```properties
storeFile=yufan-weather.jks
storePassword=******
keyAlias=yufan
keyPassword=******
```

然后 `./gradlew assembleRelease`。

## 目录结构

```
app/src/main/java/com/yufan/weather/
├── WeatherActivity.java     仅一个 Activity，承载天气页
├── WeatherPage.java         天气页全部 UI（自绘卡片 + 曲线 + 列表）
├── WeatherApi.java          三家数据源的解析与合并
├── WeatherStore.java        本地缓存与同步时间
├── WeatherSource.java       数据源 / 雨滴速度 / 组件透明度等设置
├── MiniChart.java           24 小时色带图（自绘）
├── WxParticles.java         雨丝 / 雪花动画（自绘，圆角裁剪）
├── WxArt.java               组件卡片底图
├── WidgetStrip.java         组件里的 5 小时条位图
├── WeatherWidget*.java      三款桌面组件
├── WeatherNotify.java       通知栏常驻天气
├── CityTable.java           内置城市表
├── LocationHelper.java      定位
└── Lunar.java               农历 / 月相
```

## 已知限制

- 桌面组件是 RemoteViews，只能显示静态位图，做不了动画（所以动画只放在 App 天气页顶部大卡里）。
- 组件刷新靠 `AlarmManager` 5 分钟一次，系统省电策略下可能被延后。
- 中国天气网的日历接口只到 40 天，最后两天的风级有时缺失（会显示「微风」兜底）。
- 只有中文界面。

## 协议

[MIT](LICENSE) © YuFan
