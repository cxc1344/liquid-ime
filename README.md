# LiquidIME v1.4.0 — 真·液态玻璃极简开源安卓输入法

极度轻量、高审美、物理断网的开源 Android 13+ (API 33+) 主力中文拼音输入法（对齐微信输入法交互习惯与错拼容错能力，并针对 vivo OriginOS 深度适配）。

## 实测指标与核心红线（100% 与包内资产一致）
- **体积红线（< 10MB）**：零 Jetpack Compose / AppCompat / Material 依赖；R8 压缩后应用代码 < 500KB；内置全量词库资产合计 **4,428,426 bytes（4.22 MiB）**：
  - `app/src/main/assets/dict/pinyin_trie.bin`：**4,106,925 bytes（3.92 MiB）** — 基于雾凇拼音（rime-ice `8105.dict.yaml` + `base.dict.yaml`）编译，含 **226,016** 个 Trie 节点、**87,680** 条拼音-词条映射（**87,265** 个独立汉字/词组）。
  - `app/src/main/assets/dict/bigram.bin`：**321,501 bytes（314.0 KB）** — 基于雾凇高频搭配编译，含 **7,258** 个前驱词键、**22,800** 条 Bigram 转移边。
- **隐私红线（0 联网）**：`AndroidManifest.xml` 使用 `tools:node="remove"` 物理剔除 `INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_WIFI_STATE`，全量离线运行（所有剪贴板、常用语、表情、纠错均 100% 本地完成）。
- **性能红线（120Hz 锁帧）**：原生 `View / Canvas / View.setRenderEffect` + `Choreographer`，静/抬双态切换（静止态 `RenderEffect = null` 零 Shader 开销），所有 `Paint` / `RectF` / `RuntimeShader` 零 GC 复用。
- **真·液态玻璃光学（iOS 27 Liquid Glass）**：
  - 严格限定键盘面板 `WRAP_CONTENT + Gravity.BOTTOM` + `window.setBackgroundBlurRadius(48)`（显式清除 `FLAG_BLUR_BEHIND`），仅模糊键盘下方区域，绝不误模糊上方聊天界面。
  - 候选栏顶部 **18dp 悬浮玻璃圆角** + 顶部高光脊线，键帽逐键独立均匀微边、顶部定向高光（Specular Catchlight）与按下流光高亮。
  - App 内置自适应矢量图标、架构网格实验室与实时 **Clear ↔ Default ↔ Tinted** 透明度滑块（`LiquidGlassPrefs`）。
- **微信级错拼容错与模糊音引擎（`PinyinTrieEngine` v1.4）**：
  - **模糊音（默认开启，可一键开关）**：平翘舌 `zh↔z / ch↔c / sh↔s`、`n↔l`、`f↔h` 及前后鼻音 `an↔ang / en↔eng / in↔ing`，直接融入 Viterbi 整句解码。
  - **相邻字母打反纠错**：如 `nihoa` → 你好、`jintain` → 今天、`zenem` → 怎么、`wosih` → 我是、`zhognguo` → 中国。
  - **多打/连击字母纠错**：如 `niihao` → 你好、`zhonngguo` → 中国、`woshii` → 我是。
  - **QWERTY 邻键误触纠错**：内置 26 键物理邻键表，如 `wosho` → 我是、`jinyian` → 今天、`dajua` → 大家、`nihso` → 你好。
  - **简拼与全拼混打**：支持 `zg` → 中国、`srf` → 输入法、`wxin` → 微信、`jint` → 今天、`zme` → 怎么（严格限定遍历预算，120Hz 零卡顿）。
- **微信输入法风格离线交互与面板**：
  - **空闲快捷工具栏**：未打字时候选栏自动展示 6 枚液态玻璃快捷图标（`❖ 工具` / `☺ 表情` / `⎘ 剪贴板` / `⇄ 快捷编辑` / `◧ 单手模式` / `⌄ 收起键盘`）。
  - **底行人体工学布局**：`[123]` `[☺]` `[，/。]`（轻点逗号、长按 280ms 句号）`[空格]` `[中/英]` `[换行/发送]`；顶行 `q..p` 居中微标 `1..0` 支持长按直出数字；英文模式双击空格自动 `. `。
  - **离线面板全家桶**：8 列原生态表情面板（含最近常用）、本地剪贴板历史 + 常用语抽屉（支持一键收藏剪贴板为常用语）、4×2 离线工具箱、光标方向与全选/复制/粘贴/剪切编辑面板、单手模式（全宽/右手/左手 + 侧栏一键切换）及 3 档键盘高度调节（紧凑 / 标准 / 舒适）。
- **vivo / OriginOS 专项适配**：
  - `LiquidInputContainerView` 自动叠加底部 `>= 42dp` 透明液态玻璃托底（`bottomChin`）与 `navigationBars()` 安全边距，彻底避开 OriginOS 底部地球仪/收起箭头误触。
  - `HapticEngine` 使用 `VibrationAttributes.USAGE_TOUCH`，防止静音/专注模式下按键震动被系统抑制。
  - `LiquidImeService` 开启 `directBootAware="true"` 并覆写 `onEvaluateFullscreenMode() = false`，`MainActivity` 内置启用/默认/电池白名单一键自检面板。

## 可选：重新编译词库
工程已内置开箱即用的全量 `pinyin_trie.bin` 与 `bigram.bin`，无需额外跑脚本即可直接打包 APK。如需自定义词量上限：
```bash
python3 tools/build_dict.py --rime-dir /path/to/rime-ice --max-chars 8000 --max-words 80000 --out app/src/main/assets/dict/pinyin_trie.bin
python3 tools/build_bigram.py --rime-dir /path/to/rime-ice --max-edges 30000 --out app/src/main/assets/dict/bigram.bin
```

## License
MIT License — see `LICENSE`.
