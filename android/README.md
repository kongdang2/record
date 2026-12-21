# 통번역 안드로이드 앱

웹앱(https://kongdang2.github.io/record/)을 그대로 띄우는 얇은 껍데기 앱입니다.
화면·기능은 웹앱과 같고, 안드로이드에서만 필요한 것만 더했습니다.

- **백그라운드 녹음**: 통역·대화 녹음이나 전사·정리가 도는 동안 알림창에 「녹음·통역 중」/「정리 중」이 뜨고(포그라운드 서비스), 화면을 끄거나 다른 앱을 써도 계속됩니다. 웹앱의 `KeepAwake.hold/release` 가 `window.TbAndroid.keepAlive` 를 부릅니다.
- **파일 저장**: 녹음·Word·ZIP 내려받기는 `다운로드/통번역` 폴더에 저장됩니다(index.html 의 TbNative 가 `<a download>` 를 가로챔).
- **마이크 권한·파일 고르기**: 처음 녹음할 때 마이크·알림 권한을 묻습니다.
- 웹앱 주소 밖의 링크는 기본 브라우저로 엽니다. 뒤로 단추는 앱을 끄지 않고 뒤로 보냅니다(녹음이 끊기지 않게).

## 고칠 때

- 화면·기능 수정은 지금처럼 `index.html` 만 고치면 됩니다. 앱이 웹앱 주소를 불러오므로 APK 를 다시 만들 필요가 없습니다.
- `android/` 를 고쳐 main 에 올리면 GitHub Actions(`.github/workflows/android-apk.yml`)가 APK 를 만들어 Releases 의 `android-latest` 에 올립니다:
  https://github.com/kongdang2/record/releases/download/android-latest/tongbeonyeok.apk

## 서명 열쇠

같은 열쇠로 서명해야 새 APK 가 앞의 앱 위에 덮어 설치됩니다. 저장소 Secrets 에 `TB_KEYSTORE_B64`(열쇠 파일 base64)·`TB_KEYSTORE_PASSWORD`(·선택 `TB_KEY_ALIAS`, 기본 `tb`)가 있으면 그것으로, 없으면 빌드마다 바뀌는 임시 열쇠로 서명합니다(그때는 지우고 다시 깔아야 함).
