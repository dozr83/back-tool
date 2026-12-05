#!/bin/bash
# build-app.sh —— 打包 BackTool.app（独立 app-image，自带 JDK 17 runtime）
# 供 Fnote 等外层壳调用；产物默认放 $HOME/build，不落代码盘。
#
# 用法：
#   ./build-app.sh                     正常打包
#   SKIP_MAVEN=1 ./build-app.sh        跳过 mvn，复用 target/ 下现有产物
#   OUT_DIR=/xxx ./build-app.sh        指定产物目录
set -euo pipefail
cd "$(dirname "$0")"

APP_NAME="BackTool"
MAIN_CLASS="backtool.ui.main.BackToolMain"
OUT_DIR="${OUT_DIR:-$HOME/build/backtool-dist}"
STAGE_DIR="${STAGE_DIR:-$HOME/build/backtool-stage}"
TARGET_DIR="${TARGET_DIR:-$HOME/build/backtool-target}"
JDK17="${JDK17:-$(/usr/libexec/java_home -v 17 2>/dev/null || true)}"

if [ -z "$JDK17" ] || [ ! -x "$JDK17/bin/jpackage" ]; then
  echo "[back-tool] 未找到带 jpackage 的 JDK 17" >&2
  exit 1
fi

# 编译产物放内置盘，不落代码盘（target 为符号链接，与 fnote-web 的做法一致）
mkdir -p "$TARGET_DIR"
if [ ! -L target ]; then
  rm -rf target
  ln -sfn "$TARGET_DIR" target
fi

# !dmg：屏蔽 pom 里默认激活的 jpackage DMG，只出 jar + lib
if [ "${SKIP_MAVEN:-0}" != "1" ]; then
  # 依赖插件不清理旧版本，先移除残留 jar，避免混入多版本 JavaFX
  rm -rf target/lib
  JAVA_HOME="$JDK17" mvn -q package -DskipTests -P '!dmg'
fi
JAR="$(ls target/back-tool-*.jar 2>/dev/null | grep -v '/original-' | head -1)"
if [ ! -f "$JAR" ]; then
  echo "[back-tool] 未找到 jar，请检查 mvn package 输出" >&2
  exit 1
fi

# 只把 jar + 依赖打进 app-image，避免 target 下的编译中间产物撑大体积
rm -rf "$STAGE_DIR" "$OUT_DIR"
mkdir -p "$STAGE_DIR" "$OUT_DIR"
cp "$JAR" "$STAGE_DIR/"
cp -R target/lib "$STAGE_DIR/lib"

# ---- AppleTrans dylib: download the pinned release asset ----
# No local paths and no Swift toolchain needed: fetch the prebuilt
# dylib from the pl-apple-trans GitHub release (macOS-only; the jar
# never touches it on other platforms). Bump PL_TRANS_VERSION when
# the library publishes a new release.
PL_TRANS_VERSION="v0.1.0"
PL_TRANS_URL="https://github.com/dozr83/pl-apple-trans/releases/download/${PL_TRANS_VERSION}/libAppleTrans-arm64.dylib"
if [ "$(uname)" = "Darwin" ]; then
  mkdir -p "$STAGE_DIR/bin"
  if curl -fsSL --connect-timeout 10 "$PL_TRANS_URL" -o "$STAGE_DIR/bin/libAppleTrans.dylib"; then
    chmod +x "$STAGE_DIR/bin/libAppleTrans.dylib"
    echo "[back-tool] AppleTrans dylib 已下载（${PL_TRANS_VERSION}）并打入 $STAGE_DIR/bin"
  else
    echo "[back-tool] 警告：dylib 下载失败（${PL_TRANS_URL}），苹果翻译引擎将不可用" >&2
  fi
fi

# ---- 内嵌 fnote：瘦 jar + 全部依赖，供 FnotePane 用 URLClassLoader 加载 ----
FNOTE_SRC="${FNOTE_SRC:-$(cd "$(dirname "$0")" && pwd)/../fnote}"
FNOTE_TARGET="$FNOTE_SRC/target"
# 先打包 fnote-web：生成瘦 jar(.original) 与 deps/
if [ "${SKIP_FNOTE_BUILD:-0}" != "1" ]; then
  echo "[back-tool] 打包 fnote-web ($FNOTE_SRC)"
  (cd "$FNOTE_SRC" \
    && JAVA_HOME="$JDK17" mvn -q package -DskipTests \
    && JAVA_HOME="$JDK17" mvn -q dependency:copy-dependencies -DoutputDirectory=target/deps -DincludeScope=runtime)
fi
FNOTE_STAGE="$STAGE_DIR/fnote"
mkdir -p "$FNOTE_STAGE/deps"
THIN_JAR="$(ls "$FNOTE_TARGET"/fnote-web-*.jar.original 2>/dev/null | head -1 || true)"
if [ -n "$THIN_JAR" ] && [ -f "$THIN_JAR" ]; then
  cp "$THIN_JAR" "$FNOTE_STAGE/fnote-web.jar"
  if [ -d "$FNOTE_TARGET/deps" ]; then
    cp "$FNOTE_TARGET"/deps/*.jar "$FNOTE_STAGE/deps/" 2>/dev/null || true
  fi
  echo "[back-tool] 内嵌 fnote：$(basename "$THIN_JAR") + $(ls "$FNOTE_STAGE"/deps/*.jar 2>/dev/null | wc -l | tr -d ' ') 个依赖"
else
  echo "[back-tool] 未找到 fnote 瘦 jar ($FNOTE_TARGET), app 内将不含 fnote" >&2
  rm -rf "$FNOTE_STAGE"
fi

"$JDK17/bin/jpackage" \
  --type app-image \
  --name "$APP_NAME" \
  --main-jar "$(basename "$JAR")" \
  --main-class "$MAIN_CLASS" \
  --input "$STAGE_DIR" \
  --java-options "-Dfile.encoding=UTF-8" \
  --dest "$OUT_DIR"

APP="$OUT_DIR/$APP_NAME.app"
if [ ! -x "$APP/Contents/MacOS/$APP_NAME" ]; then
  echo "[back-tool] 生成失败：$APP" >&2
  exit 1
fi

# jpackage 可能写成字符串 true，macOS 只认布尔值，否则 Retina 下会发虚
/usr/bin/plutil -replace NSHighResolutionCapable -bool true "$APP/Contents/Info.plist"

# 部署到 /Applications：先 kill 老进程，再替换
DEPLOY_TARGET="/Applications/$APP_NAME.app"
pkill -f "$APP_NAME.app/Contents/MacOS" 2>/dev/null && sleep 1 || true
rm -rf "$DEPLOY_TARGET"
cp -R "$APP" "$DEPLOY_TARGET"
echo "[back-tool] 已部署：${DEPLOY_TARGET}（$(du -sh "$DEPLOY_TARGET" | awk '{print $1}')）"

echo "[back-tool] 产物：${APP}（$(du -sh "$APP" | awk '{print $1}')）"
