@echo off
rem ============================================================================
rem  FangcunMusic / 方寸音乐 —— release 构建脚本
rem
rem  用法：
rem    build_release.cmd               使用环境变量 JAVA_HOME / GRADLE_USER_HOME
rem
rem  说明：
rem    脚本不再写死任何本机路径。需要自定义工具位置时，请在运行前设置环境变量：
rem      set JAVA_HOME=<你的 JDK 21 目录>
rem      set GRADLE_USER_HOME=<你的 Gradle 缓存目录>
rem    未设置时直接使用系统 PATH 里的 java / gradle。
rem ============================================================================

rem 切到 UTF-8，保证下方中文产物名不乱码（必须保持在任何中文行之前）
chcp 65001 >nul

rem 清残留 gradle daemon：残留 daemon 会争抢堆内存导致 R8 崩溃或
rem journal-1.lock 拒绝访问。--stop 只停当前 GRADLE_USER_HOME 下的 daemon，安全。
call gradle --stop >nul 2>&1

rem 正式构建：assembleRelease（R8 压缩已开启，见 app/build.gradle.kts）
call gradle assembleRelease --no-daemon

rem 产物校验：确认 release APK 已产出，失败则非零退出供脚本感知。
rem 产物名为「方寸音乐-release.apk」（base.archivesName），用通配匹配避免中文路径编码问题。
if not exist "app\build\outputs\apk\release\*release.apk" (
  echo [ERROR] assembleRelease 未产出 release APK，构建失败
  exit /b 1
)
for %%f in ("app\build\outputs\apk\release\*release.apk") do echo [OK] release APK 已生成: %%f
