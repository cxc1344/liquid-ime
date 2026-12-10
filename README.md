# LiquidIME v1.3.0 — 真·液态玻璃极简开源安卓输入法

极度轻量、高审美、物理断网的开源 Android 13+ (API 33+) 主力中文拼音输入法（已针对 vivo OriginOS 深度适配）。

## 实测指标与核心红线（100% 与包内资产一致）
- **体积红线（< 10MB）**：零 Jetpack Compose / AppCompat / Material 依赖；R8 压缩后应用代码 < 500KB；内置全量词库资产合计 **4,428,426 bytes（4.22 MiB）**：
  - `app/src/main/assets/dict/pinyin_trie.bin`：**4,106,925 bytes（3.92 MiB）** — 基于雾凇拼音（rime-ice `8105.dict.yaml` + `base.dict.yaml`）编译，含 **226,016** 个 Trie 节点、**87,680** 条拼音-词条映射（**87,265** 个独立汉字/词组）。
  - `app/src/main/assets/dict/bigram.bin`：**321,501 bytes（314.0 KB）** — 基于雾凇高频搭配编译，含 **7,258** 个前驱词键、**22,800** 条 Bigram 转移边。
- **隐私红线（0 联网）**：`AndroidManifest.xml` 使用 `tools:node="remove"` 物理剔除 `INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_WIFI_STATE`，全量离线运行。
- **性能红线（120Hz 锁帧）**：原生 `View / Canvas / View.setRenderEffect` + `Choreographer`，静/抬双态切换（静止态 `RenderEffect = null` 零 Shader 开销），所有 `Paint` / `RectF` / `RuntimeShader` 零 GC 复用。
- **真·液态玻璃光学（iOS 27 Liquid Glass）**：
  - 严格限定键盘面板 `WRAP_CONTENT + Gravity.BOTTOM` + `window.setBackgroundBlurRadius(48)`（显式清除 `FLAG_BLUR_BEHIND`），仅模糊键盘下方区域，绝不误模糊上方聊天界面。
  - 候选栏顶部 **18dp 悬浮玻璃圆角** + 顶部高光脊线，键帽逐键独立均匀微边与顶部定向高光（Specular Catchlight）+ 按下流光高亮。
  - App 内置自适应矢量图标、架构网格实验室与实时 **Clear ↔ Default ↔ Tinted** 透明度滑块（`LiquidGlassPrefs`）。
- **主力输入体验**：
  - **长句连打 + 简拼回退**：`PinyinTrieEngine` 内置负对数概率 Viterbi 动态规划最优切分 + 2~4 字母有界声母简拼（`nh` → 你好、`xzm` 等）+ `PinyinSegmenter` 音节切分。
  - **高效数字与动态回车**：顶行 `q..p` 右上角微标 `1..0` 支持 **280ms 长按直出数字**；回车键根据场景动态切换 `发送 / 搜索 / 完成 / 前往 / 下一项 / ↵`；英文模式下 **320ms 内双击空格** 自动插入 `. `。
  - **候选翻页与一键关闭**：`CandidateBarView` 支持横向滑动、展开 `⌄` 进入 4×4 多页 `CandidateGridView` 抽屉翻页，以及在拼音与 `✦ 预测` 模式下均可用 `✕` 一键清空/关闭。
  - **快捷标点与光标**：主键盘底行直出 `，` / `。`（英文模式自动切换 `,` / `.`），支持 `123` / `#+=` 双页符号面板、退格键左滑整行清空与空格键横向滑行移动光标。
  - **本地下一句预测**：`StaticBigramEngine` (`mmap`) + `UserLearningDb`（本地 SQLite 14 天半衰期时间衰减）+ `getTextBeforeCursor()` 上下文感知。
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
