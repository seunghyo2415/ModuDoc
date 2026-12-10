# 모두문서 (ModuDoc)

광고·결제·사용 제한 없는 **무료 오프라인 문서 앱**(Android)입니다.
HWP/HWPX, DOCX, XLSX, PPTX, PDF, TXT, 이미지(JPG/PNG/WEBP/HEIC)를 열고, 간단히 편집하고, PDF로 변환합니다.
모든 처리는 **휴대폰 안에서만** 이루어집니다. 인터넷은 **앱 새 버전 확인·받기**에만 씁니다.

## 주요 기능

| 구분 | 기능 |
|---|---|
| 보기 | HWP·HWPX·DOCX·XLSX(시트 전환)·PPTX·PDF·TXT·이미지 열기, 두 손가락 확대/축소(PDF는 두 번 탭 확대도 가능), 대각선 포함 자유 이동, 문서 내 검색 |
| 각인 사진 정리 | ① 제품 사진 촬영 → ② 각인 글자 촬영 후 원하는 줄을 탭(또는 드래그로 영역 지정)해 자동 인식 → 7번 교차 인식해 헷갈린 글자 표시·확인 → ③ `각인문자 [yy.MM.dd].jpg`(형식 변경 가능) 이름으로 USB(또는 고른 폴더)에 저장하고 휴대폰 쪽 사진 삭제(잘라내기) |
| 열기 연동 | 카카오톡·메일·파일 관리자의 "다른 앱으로 열기/공유"에서 모두문서 선택 가능 |
| PDF 변환 | 모든 형식 → PDF 저장·공유, 여러 파일 일괄 PDF 변환 |
| 편집 | HWP/HWPX/DOCX 문단 텍스트 수정·추가·삭제, 굵게/기울임/글자 크기 · XLSX 셀 수정(두 손가락 확대/축소, 대각선 이동), 행/열 추가·삭제, 시트 전환, 수식 표시 · TXT 편집 · 원본 형식으로 저장 / 다른 이름으로 저장 |
| 이미지 ↔ PDF | 여러 이미지 → PDF(드래그로 순서 변경, 용지 크기·여백·방향) · PDF → JPG/PNG(해상도, 전체/선택 페이지) · PPTX 슬라이드 → 이미지 |
| PDF 도구 | 병합, 분할, 페이지 삭제·회전·순서 변경, 용량 줄이기, 워터마크, 암호 설정(AES-256)/해제(암호를 아는 경우) |
| 스캔 · OCR | 카메라 문서 스캔(가장자리 자동 보정) → PDF, 한국어/영어 텍스트 인식 → 복사·TXT·DOCX 저장 |
| 주석 | PDF 형광펜, 펜, 텍스트 메모, 손글씨 서명(저장 후 재사용) |
| 기타 | 홈 화면(최근 파일, 즐겨찾기, 형식 필터, 파일 검색), 한국어 TTS 읽어주기, 다크 모드, Material 3 |

## 앱 업데이트

- 인터넷이 연결된 상태로 앱을 켜면 새 버전이 있는지 확인하고, 있으면 홈 화면 맨 위에 **"업데이트가 있어요 [업데이트]"**가 뜹니다.
- **[업데이트]**를 누르면 받아서 설치 화면이 열립니다. 처음 한 번은 "이 출처 허용"을 켜야 합니다(안내가 나옵니다). 기존 앱 위에 덮어 설치되어 기록·설정은 그대로입니다.
- 받은 파일은 같은 앱·같은 서명 키·더 높은 버전인지 확인한 뒤에만 설치합니다.
- 홈 → ⓘ(앱 정보) → **업데이트 확인**으로 직접 확인할 수도 있습니다.

### 새 버전 내보내는 방법 (개발용)
1. `app/build.gradle.kts`의 `versionCode`를 1 올리고 `versionName`을 바꿉니다. 바뀐 내용은 `RELEASE_NOTES.md`에 적습니다.
2. 원래 서명 키로 `./gradlew assembleRelease` → `scripts/publish-update.sh` 를 실행합니다.
3. `update/` 폴더(`modudoc.apk`, `version.json`)를 커밋해 `main`에 올리면, 휴대폰 앱이 `version.json`을 보고 업데이트 알림을 띄웁니다.
   (받은 APK는 `version.json`의 SHA-256, 앱 이름, 서명 키를 확인한 뒤에만 설치됩니다.)

## 각인 사진 정리 사용법

1. USB 메모리를 휴대폰에 꽂습니다(USB-C 메모리 또는 OTG 젠더).
2. 홈 화면 맨 위 **각인 사진 정리** → 저장 위치 **[선택]** → 왼쪽 메뉴에서 USB 드라이브를 고르고 **이 폴더 사용** → **허용**. 한 번만 하면 기억합니다.
3. **① 사진 찍기**: 저장할 제품 사진을 찍습니다(이미 찍은 사진은 [갤러리]에서 선택).
4. **② 모니터 찍기**: 각인 문자가 표시된 **컴퓨터 모니터 화면**을 찍습니다(화면 정면에서 가까이, 조명 반사·물결무늬를 피해서). 같은 줄의 `S/N:`, `제조번호` 같은 항목 이름은 자동으로 빠집니다. 인식된 줄에 네모가 표시되고(초록 = 영문+숫자가 섞인 코드로 추정), 가장 그럴듯한 줄이 자동 선택됩니다. 다른 줄은 **탭**하고, 원하는 부분만 읽으려면 손가락으로 **드래그해 네모**를 그립니다.
5. **오타 확인**: 선택한 줄을 기울기·원근(옆에서 찍은 사다리꼴)까지 반듯하게 편 뒤, 7가지 방법(확대 배율 3종·화면 물결무늬 제거용 흐림 2종·대비 강화·색 반전(어두운 화면용))으로 **7번** 읽고 글자별로 비교합니다. 한 번이라도 다르게 읽히거나 빠진 글자는 **빨간색**으로 표시되며, 눌러서 확대 사진과 비교해 맞는 글자를 골라야 저장할 수 있습니다. 결과 칸에서 직접 고칠 수도 있습니다. 화면을 아주 비스듬히 찍어야 할 때는 **화면 모서리 맞춰 찍기**(문서 스캐너, 휴대폰 안에서 처리)를 쓰면 화면 전체를 반듯하게 펴 줍니다.
6. **③ 저장하고 휴대폰에서 지우기**: `KMH8KRM362B86263 [26.12.01].jpg` 같은 이름으로 USB에 저장됩니다. **이름 형식 바꾸기**에서 `{문자}`·`{날짜}` 위치와 날짜 모양을 바꿀 수 있습니다. 같은 이름이 있으면 ` (1)`이 붙습니다.

- 화면에서 나갈 때 앱에서 찍은 사진이 남아 있으면 **갤러리에 저장할지** 묻습니다(갤러리 › 모두문서 폴더). 저장 안 함을 고르면 지우고 나가며, 다시 들어가면 빈 화면에서 시작합니다.
- 앱에서 찍은 사진은 갤러리에 남지 않고, USB에 제대로 저장된 것(파일 크기)을 확인한 뒤에만 삭제합니다.
- [갤러리]에서 고른 사진은 기기에 따라 앱이 지울 권한이 없을 수 있으며, 그때는 "원본 남음"으로 표시됩니다.
- 7번 모두 같은 글자로 읽혀도 같은 방향으로 틀릴 가능성(예: 화면 글꼴에서 0과 O가 비슷한 경우)은 0이 아닙니다. 저장 전에 확대 사진과 한 번 더 비교하는 것을 권장합니다.

## 개인정보

- 인터넷(`INTERNET`)은 **앱 업데이트 확인·받기**에만 씁니다. 앱이 GitHub(`seunghyo2415/ModuDoc` 저장소의 `update/version.json`)에 "최신 버전 번호"를 묻고, 새 버전이 있으면 설치 파일을 받는 것이 전부입니다. 문서·사진·인식한 글자는 전송하지 않습니다.
- 문서 보기 화면(WebView)은 네트워크 읽기를 차단합니다.
- ML Kit(글자 인식)의 사용 통계 전송 기능은 매니페스트에서 꺼 두었습니다.
- 파일 접근은 Android 저장소 접근 프레임워크(SAF)로 사용자가 고른 파일에만 합니다.
- 최근 파일 목록·즐겨찾기·서명 이미지는 앱 내부 저장소에만 저장되며, 백업(클라우드/기기 이전)에서 제외됩니다.

## 구조

```
core/   순수 Kotlin(JVM) 모듈 – 문서 파싱·HTML 변환·편집 (Android 의존성 없음, 단위 테스트 가능)
  docx/ xlsx/ pptx/   OOXML 직접 파싱(DOM) → HTML, DOCX/XLSX 편집
  hwp/                hwplib 기반 HWP 5.x → HTML, 문단 편집
  hwpx/               HWPX(OWPML) 직접 파싱 → HTML, 무손실 문단 편집
  txt/                인코딩 자동 판별(UTF-8/UTF-16/CP949)
  label/              각인 문자 정리·파일 이름 규칙
app/    Android 앱 – Jetpack Compose UI, MVVM(ViewModel + StateFlow)
  feature/home viewer editor imagepdf pdftools scan ocr annotate batch tts convert label
  data/   SAF 파일 접근, 최근 파일(DataStore)
```

- 문서 → HTML → WebView 표시, PDF 변환은 오프스크린 WebView 인쇄(`PdfPrinter`)로 처리합니다.
- PDF 보기는 Android `PdfRenderer`, PDF 편집 도구는 PdfBox-Android를 씁니다.
- 큰 파일(50MB 이상)도 모든 작업이 코루틴(백그라운드)에서 진행률 표시와 함께 실행되어 화면이 멈추지 않습니다.

## 빌드 방법

### 준비물
- JDK 21 (Java 17 바이트코드로 컴파일)
- Android SDK: `platforms;android-37.2`, `build-tools;37.0.0`
- 도구 버전: Android Gradle Plugin 9.5.3, Gradle 9.9.3(wrapper 포함), Kotlin 2.5.0, compileSdk/targetSdk 37, minSdk 26

`local.properties`에 SDK 경로를 적거나 `ANDROID_HOME` 환경 변수를 설정합니다.
```
sdk.dir=/path/to/Android/sdk
```

### 서명 키(keystore) 만들기 — 최초 1회
```bash
mkdir -p keystore
keytool -genkeypair -v -keystore keystore/modudoc-release.jks -alias modudoc \
  -keyalg RSA -keysize 2048 -validity 10000
```
프로젝트 루트에 `keystore.properties`를 만듭니다(이 파일과 `*.jks`는 `.gitignore`에 포함되어 커밋되지 않습니다).
```properties
storeFile=keystore/modudoc-release.jks
storePassword=키스토어_비밀번호
keyAlias=modudoc
keyPassword=키_비밀번호
```
파일 대신 환경 변수 `MODUDOC_KEYSTORE_PATH`, `MODUDOC_KEYSTORE_PASSWORD`, `MODUDOC_KEY_ALIAS`, `MODUDOC_KEY_PASSWORD`도 사용할 수 있습니다.

> ⚠️ keystore 파일과 비밀번호를 잃어버리면 같은 앱으로 **업데이트 설치가 불가능**합니다. 안전한 곳에 백업하세요.

### APK 빌드
```bash
./gradlew :core:test            # 문서 변환·편집 테스트 (+ 샘플 문서 생성)
./gradlew assembleRelease       # 서명된 APK
```
결과: `app/build/outputs/apk/release/app-release.apk`

서명 설정이 없으면 release 빌드는 서명되지 않은 APK가 되므로 설치할 수 없습니다. 테스트용이라면 `./gradlew assembleDebug`(`app-debug.apk`)를 써도 됩니다.

### GitHub Actions로 빌드
`.github/workflows/build.yml`이 포함되어 있습니다. 저장소에 push하거나 Actions 탭 → **Build APK** → **Run workflow**를 누르면 테스트 후 APK를 빌드하고, 실행 결과 화면의 **Artifacts → modudoc-apk**에서 내려받을 수 있습니다.

항상 같은 키로 서명하려면 저장소 **Settings → Secrets and variables → Actions**에 다음을 등록하세요.

| Secret | 값 |
|---|---|
| `KEYSTORE_BASE64` | `base64 -w0 keystore/modudoc-release.jks` 출력 (macOS: `base64 -i 파일`) |
| `KEYSTORE_PASSWORD` | 키스토어 비밀번호 |
| `KEY_ALIAS` | `modudoc` |
| `KEY_PASSWORD` | 키 비밀번호 |

Secrets가 없으면 빌드마다 임시 키로 서명합니다(설치는 되지만, 다음 버전을 설치하려면 기존 앱을 먼저 지워야 합니다).

## 휴대폰에 설치하기

1. `app-release.apk`를 휴대폰으로 옮깁니다(USB, 메일, 클라우드, 카카오톡 "나에게 보내기" 등).
2. 파일 관리자에서 APK를 누릅니다.
3. "보안상의 이유로 이 출처의 알 수 없는 앱을 설치할 수 없습니다"가 나오면 **설정 → 이 출처 허용**(또는 *설정 → 애플리케이션 → 특수 접근 → 출처를 알 수 없는 앱 설치*)에서 해당 앱(파일 관리자/브라우저 등)을 허용합니다.
4. 돌아와서 **설치**를 누릅니다. Play 프로텍트 경고가 나오면 "무시하고 설치"를 선택합니다.
5. 설치 후에는 보안을 위해 "출처를 알 수 없는 앱" 허용을 다시 꺼두는 것을 권장합니다.

PC에서 USB 디버깅을 켰다면: `adb install -r app/build/outputs/apk/release/app-release.apk`

지원: Android 8.0(API 26) 이상, ARM 기기(arm64-v8a / armeabi-v7a).

## 테스트 방법 (샘플 파일)

`./gradlew :core:test`를 실행하면 테스트가 샘플 문서를 생성해 변환·편집 왕복을 검증합니다.
생성 위치: `core/build/samples/`
(`sample.docx`, `sample.xlsx`, `sample.pptx`, `sample.hwpx`, `sample.hwp`, `sample_euckr.txt`)

| 단계 | 확인 항목 |
|---|---|
| 1 구조·이미지/PDF | 이미지 여러 장 → PDF(순서 변경, A4/여백), 만든 PDF 열기·검색, PDF → 이미지 |
| 2 OOXML | 샘플 DOCX(표·병합 셀·서식), XLSX(시트 2개·날짜·수식), PPTX 열기 → PDF 저장 |
| 3 HWP/HWPX | 샘플 HWP/HWPX 열기(문단·표) → PDF 저장 |
| 4 편집 | 문단 수정/추가/삭제 후 저장 → 다시 열어 반영 확인, XLSX 셀·행·열 편집 후 Excel/한컴오피스에서 열기 |
| 5 도구·스캔·OCR | PDF 병합/분할/회전/압축, 스캔, 이미지/PDF OCR → TXT/DOCX |
| 6 기타 | 주석·서명 저장, 암호 설정 후 다시 열기(암호 입력), 워터마크, TTS |
| 각인 사진 | 각인 사진 촬영 → 줄 탭/영역 드래그 인식 → USB 저장 후 파일 이름·날짜 확인, 휴대폰 임시 사진 삭제 확인 |

기기에 샘플 복사: `adb push core/build/samples/. /sdcard/Download/`
앱 모듈 단위 테스트: `./gradlew :app:testDebugUnitTest`

## 사용 라이브러리와 라이선스

| 라이브러리 | 용도 | 라이선스 |
|---|---|---|
| AndroidX (Core, Activity, Lifecycle, Navigation, DataStore, DocumentFile, ExifInterface) | 앱 기반 | Apache-2.0 |
| Jetpack Compose, Material 3 | UI | Apache-2.0 |
| Kotlin 표준 라이브러리, kotlinx.coroutines | 언어/비동기 | Apache-2.0 |
| [hwplib](https://github.com/neolord0/hwplib) 1.1.11 | HWP 5.x 읽기/쓰기 | Apache-2.0 |
| [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) 2.0.27.0 (내장 BouncyCastle 포함) | PDF 병합·분할·암호·워터마크·주석 | Apache-2.0 (BouncyCastle: MIT 계열) |
| [Coil 3](https://github.com/coil-kt/coil) | 이미지 표시 | Apache-2.0 |
| [Reorderable](https://github.com/Calvin-LL/Reorderable) | 드래그 순서 변경 | Apache-2.0 |
| Android `PdfRenderer`, `WebView`, `TextToSpeech` | PDF 보기, 문서 표시/인쇄, 읽어주기 | Android 플랫폼(AOSP, Apache-2.0) |
| Google ML Kit Text Recognition (Korean) 16.0.1 | OCR (모델 앱 내장, 오프라인) | **무료이나 오픈소스 아님** – [ML Kit 이용약관](https://developers.google.com/ml-kit/terms) |
| Google ML Kit Document Scanner 16.0.0 | 카메라 문서 스캔 | **무료이나 오픈소스 아님** – Google Play 서비스 필요 |

상용 라이선스가 필요한 라이브러리는 쓰지 않습니다. ML Kit 두 가지만 무료·비공개 소스(Google 약관)이며, 완전한 오픈소스 빌드가 필요하면 `ocr`/`scan` 기능과 해당 의존성을 제거하면 됩니다(스캔은 이미지 → PDF로 대체 가능).

### 추천 라이브러리를 대체한 이유
- **Apache POI → 자체 OOXML 파서**: POI는 Android에서 APK가 수십 MB 늘고, StAX/XMLBeans/log4j로 R8 설정이 까다로우며, PPTX 렌더링(XSLF)은 Android에 없는 `java.awt`에 의존합니다. DOCX/XLSX/PPTX는 ZIP+XML이므로 DOM으로 직접 읽고 쓰는 쪽이 가볍고 원본 보존(수정하지 않은 부분 그대로)에 유리합니다.
- **hwpxlib → 자체 HWPX 처리**: 전체 객체 모델로 읽었다 다시 쓰면 지원하지 않는 요소가 손실될 수 있어, 수정한 문단만 바꾸고 나머지 XML은 그대로 두는 방식을 택했습니다.
- **PdfDocument → PdfBox JPEGFactory(이미지→PDF)**: 사진을 JPEG 그대로 넣어 결과 PDF가 훨씬 작습니다.

## 알려진 한계 (솔직하게)

- **HWP/HWPX 레이아웃**: 문단·글자 모양·표(병합 포함)·그림·글상자는 표시하지만, 한컴오피스와 똑같은 쪽 배치는 아닙니다. 머리말/꼬리말, 각주/미주, 도형·그리기 개체, 수식, 차트, 쪽 테두리/배경, 다단은 표시되지 않거나 단순화됩니다. EMF/WMF 그림은 표시되지 않습니다.
- **HWP 3.x 이하(구버전) 및 배포용(읽기 전용 암호화) HWP 문서**는 열 수 없습니다.
- **DOCX/PPTX**: 머리말/꼬리말, 각주, 도형(SmartArt·차트), 애니메이션은 생략되거나 단순화됩니다. 글꼴은 기기에 설치된 글꼴로 대체됩니다.
- **편집**: 그림·필드·도형이 들어간 문단은 보호를 위해 편집할 수 없습니다. 편집한 문단은 하나의 글자 서식으로 저장됩니다(문단 내 부분 서식 혼합 불가). HWP에서 탭/줄바꿈은 공백으로 저장됩니다.
- **XLSX**: 수식은 표시만 하며 앱에서 재계산하지 않습니다(저장 시 "열 때 다시 계산" 표시 → Excel 등에서 재계산). 행/열 추가·삭제 시 다른 셀의 수식 참조는 자동으로 조정되지 않습니다. 시트당 5,000행까지 표시합니다.
- **PDF 검색**은 Android 15(API 35) 이상에서만 지원됩니다.
- **문서 → PDF 자동 저장**은 Android 인쇄 프레임워크의 내부 API를 사용합니다. 일부 기기에서 실패하면 시스템 인쇄 화면("PDF로 저장")으로 자동 전환됩니다.
- **스캔**은 Google Play 서비스가 있는 기기에서만 동작합니다(없으면 사진 → PDF로 안내). **HEIC**는 Android 9 이상에서 지원됩니다.
- **파일 검색**은 기기 전체가 아니라 앱에서 연 적 있는 파일(최근 목록) 기준입니다.
- 이 저장소의 빌드 환경에서는 에뮬레이터를 실행할 수 없어 JVM 단위 테스트와 빌드 검증까지만 자동화되어 있습니다. 실제 기기에서의 동작 확인을 권장합니다.
