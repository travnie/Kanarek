[Polski](README_pl.md) · [English](README.md) · **简体中文**

> Feature details and integration docs are maintained in the [English README](README.md).

<div align="center">

<img src="assets/kanarek.svg" alt="Kanarek" width="96">

# Kanarek

**Android 新闻阅读器与桌面小组件，同时提供后台广播/IPTV 播放。**

[![android CI](https://img.shields.io/github/actions/workflow/status/travnie/kanarek/android-ci.yml?label=android%20CI&logo=android&logoColor=white&style=flat-square)](https://github.com/travnie/kanarek/actions/workflows/android-ci.yml)
[![worker CI](https://img.shields.io/github/actions/workflow/status/travnie/kanarek/worker-ci.yml?label=worker%20CI&logo=cloudflare&logoColor=white&style=flat-square)](https://github.com/travnie/kanarek/actions/workflows/worker-ci.yml)
[![last commit](https://img.shields.io/github/last-commit/travnie/kanarek?color=FFC107&logo=git&logoColor=111&style=flat-square)](https://github.com/travnie/kanarek/commits/main)
[![license](https://img.shields.io/github/license/travnie/kanarek?color=FFC107&logo=opensourceinitiative&logoColor=white&style=flat-square)](https://spdx.org/licenses/MIT)<br>
[![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/) [![TypeScript](https://img.shields.io/badge/TypeScript-3178C6?style=flat-square&logo=typescript&logoColor=white)](https://www.typescriptlang.org/) ![Gradle](https://img.shields.io/badge/Gradle-02303A?logo=gradle&logoColor=fff&style=flat-square) [![Cloudflare Worker](https://img.shields.io/badge/Worker-F38020?style=flat-square&logo=cloudflareworkers&logoColor=white)](https://developers.cloudflare.com/workers/)<br>
![CodeRabbit Pull Request Reviews](https://img.shields.io/coderabbit/prs/github/travnie/Kanarek?utm_source=oss&utm_medium=github&utm_campaign=travnie%2FKanarek&labelColor=171717&color=FF570A&link=https%3A%2F%2Fcoderabbit.ai&label=CodeRabbit) <a href="https://app.codacy.com/gh/travnie/Kanarek/dashboard?utm_source=gh&utm_medium=referral&utm_content=&utm_campaign=Badge_grade"><img alt="Codacy grade" src="https://app.codacy.com/project/badge/Grade/32aa79f901a14045af03f40a17cf4466"/></a> <a href="https://app.deepsource.com/gh/travnie/Kanarek/" target="_blank"><img alt="DeepSource" title="DeepSource" src="https://app.deepsource.com/gh/travnie/Kanarek.svg/?label=active+issues&show_trend=false&token=8KVyvyxKXZg5RWk7YMq4BDdk"/></a>  
<a href="https://deepwiki.com/travnie/Kanarek"><img src="https://img.shields.io/badge/travnie-%2FKanarek-blue.svg?logo=data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACwAAAAyCAYAAAAnWDnqAAAAAXNSR0IArs4c6QAAA05JREFUaEPtmUtyEzEQhtWTQyQLHNak2AB7ZnyXZMEjXMGeK/AIi+QuHrMnbChYY7MIh8g01fJoopFb0uhhEqqcbWTp06/uv1saEDv4O3n3dV60RfP947Mm9/SQc0ICFQgzfc4CYZoTPAswgSJCCUJUnAAoRHOAUOcATwbmVLWdGoH//PB8mnKqScAhsD0kYP3j/Yt5LPQe2KvcXmGvRHcDnpxfL2zOYJ1mFwrryWTz0advv1Ut4CJgf5uhDuDj5eUcAUoahrdY/56ebRWeraTjMt/00Sh3UDtjgHtQNHwcRGOC98BJEAEymycmYcWwOprTgcB6VZ5JK5TAJ+fXGLBm3FDAmn6oPPjR4rKCAoJCal2eAiQp2x0vxTPB3ALO2CRkwmDy5WohzBDwSEFKRwPbknEggCPB/imwrycgxX2NzoMCHhPkDwqYMr9tRcP5qNrMZHkVnOjRMWwLCcr8ohBVb1OMjxLwGCvjTikrsBOiA6fNyCrm8V1rP93iVPpwaE+gO0SsWmPiXB+jikdf6SizrT5qKasx5j8ABbHpFTx+vFXp9EnYQmLx02h1QTTrl6eDqxLnGjporxl3NL3agEvXdT0WmEost648sQOYAeJS9Q7bfUVoMGnjo4AZdUMQku50McDcMWcBPvr0SzbTAFDfvJqwLzgxwATnCgnp4wDl6Aa+Ax283gghmj+vj7feE2KBBRMW3FzOpLOADl0Isb5587h/U4gGvkt5v60Z1VLG8BhYjbzRwyQZemwAd6cCR5/XFWLYZRIMpX39AR0tjaGGiGzLVyhse5C9RKC6ai42ppWPKiBagOvaYk8lO7DajerabOZP46Lby5wKjw1HCRx7p9sVMOWGzb/vA1hwiWc6jm3MvQDTogQkiqIhJV0nBQBTU+3okKCFDy9WwferkHjtxib7t3xIUQtHxnIwtx4mpg26/HfwVNVDb4oI9RHmx5WGelRVlrtiw43zboCLaxv46AZeB3IlTkwouebTr1y2NjSpHz68WNFjHvupy3q8TFn3Hos2IAk4Ju5dCo8B3wP7VPr/FGaKiG+T+v+TQqIrOqMTL1VdWV1DdmcbO8KXBz6esmYWYKPwDL5b5FA1a0hwapHiom0r/cKaoqr+27/XcrS5UwSMbQAAAABJRU5ErkJggg==" alt="DeepWiki"></a> <a href="https://doi.org/10.5281/zenodo.22022840"><img src="https://zenodo.org/badge/DOI/10.5281/zenodo.22022840.svg" alt="DOI"></a>

</div>

Kanarek 在一个原生 Android 应用中整合三类工具：

- **新闻：** RSS/Atom 阅读器、离线文章、通知与轮播小组件。
- **广播与电视：** 后台播放、播放列表、Cast 与播放器小组件。
- **工具：** Codebench、Docbench 和 Streambench，用于二维码、文档及播放列表；CI 构建的 APK 内置离线 Web 工具。

可选的 Cloudflare Worker 能加速抓取并提供额外网络功能，但并非必需。普通 RSS/Atom 源可以直接在设备上解析。

## 亮点

### 新闻

- 可调整大小的轮播小组件，支持手动切换和每个小组件独立设置；
- 自定义 RSS 2.0 / Atom 源，并支持 OPML 导入与导出；
- 本地搜索、来源过滤，以及可选的标题排序模式；
- 已读状态、收藏文章，以及可选的离线纯文本；
- 配置可信 Worker 后可使用简洁文章预览；
- 可选的新文章通知与静默时段；
- 单个来源暂时故障时，仍保留最后一次成功获取的内容。

### 阅读器数据与恢复

- 存储页面显示 feed 与图片缓存大小，支持手动清理；
- 每篇文章的已读、隐藏、收藏记录及可选离线内容；
- 可移植备份与恢复阅读设置、订阅源、电台和收藏文章（不含已读与隐藏记录）。

### 广播与 IPTV

- 基于 Media3/ExoPlayer 的后台播放，并接入系统媒体控制；
- M3U/M3U8 导入、导出和编辑；
- 广播、电视、频道分组、收藏与正在播放的元数据；
- 通过 Radio Browser 目录发现电台；
- 缺失频道 logo 时使用 iptv-org 与 favicon 回退；
- 支持播放列表提供的 `User-Agent` 和 `Referer`；
- `play` flavor 支持 Google Cast，`foss` flavor 不依赖 Google 服务。

### 工具与 Benches

- **Codebench：** 创建和扫描二维码/条码，支持快捷设置扫描磁贴，执行外部操作前确认。
- **Docbench：** 编辑、转换和导出支持的文档与文本文件。
- **Streambench：** 检查播放列表、XMLTV 和流诊断，不替代 Kanarek 的播放器或电台库。
- CI 发布/预览 APK 内置三个固定版本的便携 Bench，通过隔离的 HTTPS 风格 WebView 资源源加载；也可选择托管模式。
- 通过 Android 的打开方式/分享流程导入支持的文件，内置模式支持通过系统文档选择器导出。导入受限且只读，不覆盖原文件。

离线支持仅适用于内置工具，不包括远程流、在线提供商或托管模式。[工具集成](docs/TOOLS_INTEGRATION.md)。

## 安装

[![下载 APK](https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD%20APK-238636?style=for-the-badge&logo=android&logoColor=white)](https://github.com/travnie/kanarek/releases)

- `play`：包含 Google Cast；
- `foss`：无 GMS，面向 FOSS / F-Droid 环境。

最低支持 Android 8.0（API 26）。

## 快速开始

1. 安装你需要的 APK flavor。
2. 打开 Kanarek，选择 **News**、**Radio & TV** 或 **Tools**。
3. 添加 RSS/Atom 来源，或导入 OPML。
4. 手动添加电台、搜索广播目录，或导入 M3U/M3U8 播放列表。
5. 打开 Tools 或将支持的文件分享给 Kanarek；添加快捷设置扫描磁贴。
6. 长按 Android 主屏，打开 **Widgets**，添加任一 Kanarek 小组件。

Backend URL 可以留空：普通 feed 刷新仍在设备本地完成，而 feed 发现、电台搜索和 logo 查询可以使用 Kanarek 内置的默认服务。只有在希望把普通 feed 刷新转发到自己的 Worker，或需要简洁阅读器提取、同步状态等运营方控制功能时，才需要设置自己的 Worker URL。

## 文档

- [工具、Benches 与文件分享](docs/TOOLS_INTEGRATION.md)
- [架构](docs/ARCHITECTURE.md)
- [构建、测试与 CI](docs/DEVELOPMENT.md)
- [Cloudflare Worker 与 API](docs/WORKER.md)
- [项目历史](docs/HISTORY.md)
- [F-Droid 提交说明](docs/FDROID.md)

Kanarek 在 2026 年 8 月之前开发于 [trvny/feeds](https://github.com/trvny/feeds)，之后连同完整历史一起拆分到本仓库。

## 开发

仓库有意不提交 Gradle wrapper 脚本。全新 clone 后，请先安装 `gradle/wrapper/gradle-wrapper.properties` 指定的精确 Gradle 版本，再生成 wrapper：

```bash
GRADLE_VERSION=$(sed -n 's#^distributionUrl=.*/gradle-\([0-9][A-Za-z0-9.-]*\)-\(bin\|all\)\.zip$#\1#p' gradle/wrapper/gradle-wrapper.properties)
command -v gradle >/dev/null || { echo "Install Gradle $GRADLE_VERSION first" >&2; exit 1; }
gradle --version | grep -F "Gradle $GRADLE_VERSION" >/dev/null || { echo "Use Gradle $GRADLE_VERSION to bootstrap the wrapper" >&2; exit 1; }
gradle wrapper --gradle-version "$GRADLE_VERSION" --no-daemon
./gradlew assembleDebug
./gradlew testPlayDebugUnitTest
```

本地 APK 内置离线 Benches 需要 Node 24（含 npm）、git、Bash 4+ 和 `sha256sum`。构建前准备固定版本的资源：

```bash
bash .github/scripts/stage-benches.sh && ./gradlew assembleDebug
```

## [许可证](LICENSE)

[![License](https://www.shieldcn.dev/github/license/travnie/kanarek.svg?variant=branded&size=xm&mode=light&theme=neutral&font=jetbrains-mono)](https://spdx.org/licenses/MIT)

---
## 💬 抽屉里的引语
<!-- markdownlint-disable MD033 -->
<!--STARTS_HERE_QUOTE_README-->
<i>❝In a relationship, you need somebody who's going to call you out, not somebody who's going to let everything slide. You need somebody who doesn't want to live without you, but can. Not somebody that is dependent, but somebody who is stronger with you. A relationship is two people, not one — Elizabeth Olsen❞</i>
<!--ENDS_HERE_QUOTE_README-->
<!-- markdownlint-enable MD033 -->

