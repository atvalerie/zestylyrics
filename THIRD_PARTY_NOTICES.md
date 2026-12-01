# Third-party notices

Spicy Lyrics Mobile is licensed under the [GNU Affero General Public License, version 3](LICENSE). It adapts code and data from the projects below and bundles the fonts listed at the end. Each keeps its own license and copyright.

## Adapted code

| Project | What Spicy Lyrics Mobile adapts | License |
| --- | --- | --- |
| [Spicy Lyrics](https://github.com/Spikerko/spicy-lyrics) by Spikerko and contributors | The lyrics renderer: layout, word and line animation, scrolling, interludes, the song header, controls and settings styling, TTML parsing and romanization rules, and SLObjPack (the API's lyrics encoding, Kotlin port by Spikerko) | AGPL-3.0 |
| [Spicy Lyrics fork](https://github.com/iPixelGalaxy/spicy-lyrics) by iPixelGalaxy | Settings layout, source cards, the legacy background and pop-up styling | AGPL-3.0 |
| [mild-lyrics](https://github.com/gcoolL/mild-lyrics) by gcoolL | Source fetching order, lyric blends and Genius romanization alignment | N/A |
| [@kawarp/core](https://github.com/better-lyrics/kawarp) 1.2.2, Copyright (c) 2026 Better Lyrics | The animated background | MIT |
| [braccato](https://github.com/better-lyrics/braccato) (`next` branch, `packages/core-rs` and the stylesheets in `packages/core`), Copyright (c) 2025 Better Lyrics | The Braccato renderer style: song building, line layout, theme reading, scrolling, painting, the GPU line pages and shaders, and its built-in stylesheets | MIT |
| [rics](https://github.com/better-lyrics/rics) 0.3.22, Copyright (c) 2025 Better Lyrics | The theme language compiler for Braccato themes | MIT |
| [cubic-spline](https://github.com/morganherlocker/cubic-spline), Copyright (c) 2014 Morgan Herlocker | Spline interpolation for word animation | MIT |
| [spr](https://github.com/Fraktality/spr), Copyright (c) 2023 Fractality | Spring simulation | MIT |
| [pinyin](https://github.com/hotoo/pinyin) 4.0.0, Copyright (c) 闲耘 | Chinese romanization, its character dictionary (`core/src/main/resources/romanization/pinyin.txt`) and its word dictionary (`core/src/main/resources/romanization/pinyin-phrases.txt`) | MIT |
| [kuroshiro](https://github.com/hexenq/kuroshiro) 1.2.0, Copyright (c) 2015-2021 Hexen Qi | Japanese romanization rules and Hepburn table | MIT |
| [aromanize-js](https://github.com/fujaru/aromanize-js), Copyright (c) 2017 Fajar Chandra | Korean romanization rules | MIT |
| Lyrica's lrcmux adapter | The LRCMux lyrics source | MIT |

## Libraries

Kuromoji (Apache-2.0), OkHttp and Retrofit (Apache-2.0), Gson (Apache-2.0), Coil (Apache-2.0), Haze (Apache-2.0), Timber (Apache-2.0), Kotlin and kotlinx.coroutines (Apache-2.0) AndroidX (Apache-2.0) and ML Kit GenAI (Google's ML Kit terms) are used as dependencies under their own licenses.

## Fonts

| Font | License |
| --- | --- |
| [Vazirmatn](https://github.com/rastikerdar/vazirmatn), Copyright 2015 The Vazirmatn Project Authors | SIL Open Font License 1.1 |
| [Noto Sans Georgian](https://github.com/notofonts/georgian), Copyright 2022 The Noto Project Authors | SIL Open Font License 1.1 |
| [Satoshi](https://www.fontshare.com/fonts/satoshi) by Indian Type Foundry, the Braccato style's default font. It is not bundled: the app downloads it from Fontshare the first time it's needed and keeps it on the device | ITF Free Font License |

## MIT License

The MIT-licensed projects above are used under these terms:

> Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
