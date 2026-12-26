# RaksAttendance

Paper/Spigot 1.20.4~1.21.x 서버용 한글 출석체크 플러그인입니다. 플레이어는 GUI에서 하루 한 번 출석하고, 연속 출석 일수에 따라 추가 보상을 받습니다. 별도의 데이터베이스나 다른 플러그인은 필요하지 않습니다.

**다운로드:** [v1.0.0 릴리즈](https://github.com/yuhanlagseu88-tech/RaksAttendance/releases/tag/v1.0.0) · [직접 다운로드](https://raks-studio.pages.dev/downloads/RaksAttendance-1.0.0.jar)

## 기능

- `/출석`으로 27칸 한글 출석체크 창을 열고 중앙 버튼을 눌러 출석합니다.
- 한국 시간(Asia/Seoul, KST) 자정에 초기화되며, 하루 한 번만 보상을 받을 수 있습니다.
- 누적 출석일과 연속 출석일을 기록합니다. 하루라도 빠지면 연속 출석은 다시 1일부터 시작하고 누적 출석일은 유지됩니다.
- 출석 기록은 `plugins/RaksAttendance/data.yml`에 저장됩니다.

## 설치

1. 서버를 종료합니다.
2. `RaksAttendance-1.0.0.jar`를 서버의 `plugins` 폴더에 넣습니다.
3. 서버를 시작하면 `plugins/RaksAttendance/config.yml`이 생성됩니다.

Minecraft 1.20.4는 Java 17 이상이 필요하며, 이후 버전은 해당 서버가 요구하는 Java 버전을 사용하세요. Folia는 지원하지 않습니다.

## 명령어

| 명령어 | 설명 | 권한 |
| --- | --- | --- |
| `/출석` (`/attendance`, `/ㅊㅅ`) | 출석체크 창 열기 | `raksattendance.use` (기본: 모든 플레이어) |
| `/출석관리 reload` | 설정 다시 불러오기 | `raksattendance.admin` (기본: OP) |
| `/출석관리 reset <닉네임>` | 해당 플레이어의 출석 기록 전체 초기화 | `raksattendance.admin` (기본: OP) |

출석 기록을 초기화하면 누적 출석일과 연속 출석일이 모두 삭제되고, 당일 보상도 다시 받을 수 있습니다.

## 보상 설정

| 조건 | 기본 보상 |
| --- | --- |
| 매일 | 빵 8개, 경험치 10 |
| 연속 3일 | 철 주괴 8개 |
| 연속 7일 | 금 주괴 8개, 에메랄드 4개 |
| 연속 14일 | 다이아몬드 3개 |
| 연속 30일 | 다이아몬드 10개, 황금 사과 3개 |

연속 출석 보너스는 해당 날짜에 기본 보상과 함께 지급됩니다. `plugins/RaksAttendance/config.yml`에서 콘솔 명령어로 보상을 변경할 수 있습니다. `%player%`, `%uuid%`, `%streak%`, `%total%`, `%date%`를 사용할 수 있습니다. 보상을 변경한 뒤에는 `descriptions`의 GUI 설명도 수정하고 `/출석관리 reload`를 실행하세요.

## 빌드

JDK 21과 Maven이 필요합니다. Spigot API 1.20.4로 컴파일하며 Java 17 바이트코드를 생성합니다.

```bash
export JAVA_HOME=/path/to/jdk21
mvn -B clean package
```

빌드 결과물은 `target/RaksAttendance-1.0.0.jar`입니다. `./build.sh`를 실행하면 결과물을 프로젝트 최상위 폴더에도 복사합니다.

## English summary

RaksAttendance is a free daily attendance plugin for Paper/Spigot 1.20.4–1.21.x servers. It provides a Korean-language GUI, tracks total and consecutive attendance days, and resets at midnight Korea Standard Time (UTC+9). Rewards are configurable console commands, and player data is stored locally in a YAML file. No database or additional plugins are required. Folia is not supported.

To install, place the JAR from the [latest release](https://github.com/yuhanlagseu88-tech/RaksAttendance/releases/latest) in your server's `plugins` folder and start the server. Players can use `/attendance` to open the menu.

## 제작 및 문의

락스 봇 제작소 · [웹사이트](https://raks-studio.pages.dev/) · [Discord](https://discord.gg/YkevSde8hg)

기능 추가나 커스텀 제작은 Discord 서버의 `#외주-문의` 채널에서 문의해 주세요.
