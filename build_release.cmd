@echo off
rem MimuMusic release build: set local JDK21 + Gradle cache, then assembleRelease
rem 0.10.2 (task B): APK renamed to 方寸音乐-release.apk via base.archivesName;
rem switch console to UTF-8 first so the Chinese filename below is not garbled
rem (this .cmd is now saved as UTF-8; the chcp must stay before any Chinese line).
chcp 65001 >nul
set JAVA_HOME=D:\DevTools\jdk\jdk-21
set GRADLE_USER_HOME=D:\DevTools\caches\gradle-home

rem 清残留 gradle daemon：0.10.0 曾因残留 daemon 争抢堆内存导致 R8 崩溃 daemon，
rem journal-1.lock 拒绝访问亦是同因；--stop 只停本 GRADLE_USER_HOME 下的 daemon，安全
call D:\DevTools\gradle\gradle-8.14.3\bin\gradle.bat --stop

rem 正式构建：assembleRelease（R8 恢复第一步，见 build.gradle.kts release 块注释）
call D:\DevTools\gradle\gradle-8.14.3\bin\gradle.bat assembleRelease --no-daemon

rem assembleRelease 校验：确认正式签名 APK 已产出，失败则非零退出供工作流感知。
rem 0.10.2 起产物名为 方寸音乐-release.apk（base.archivesName，见 app/build.gradle.kts）；
rem 校验改用通配匹配，避免中文路径在批处理里因编码问题误判。
if not exist "app\build\outputs\apk\release\*release.apk" (
  echo [ERROR] assembleRelease 未产出 release APK，构建失败
  exit /b 1
)
for %%f in ("app\build\outputs\apk\release\*release.apk") do echo [OK] release APK 已生成: %%f
