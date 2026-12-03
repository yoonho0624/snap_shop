# 제목: 저장소 루트로 열어 실행하면 .env를 못 읽어 DB 접속이 거부됨

- 날짜: 2026-12-03
- 영역: 인프라
- 키워드: 작업 디렉터리, spring.config.import, optional, 프로필, 설정 키 불일치, SSH 터널

## 문제 상황
- IntelliJ에서 `D:\shop\back`만 열어 실행하면 클라우드 DB(GCP VM의 MySQL, SSH 터널 3308)에 정상 접속됐다.
- 프론트 작업 때문에 저장소 루트 `D:\shop`을 열어 같은 `ShopApplication`을 실행하면 DB 접속 단계에서 실패했다.

```
Access denied for user 'shop_user'@'172.18.0.1' (using password: YES)
Unable to determine Dialect without JDBC metadata
```

- 그 전에는 프로필이 안 잡혀 로컬 MySQL로 접속하는 오류(`'root'@'localhost'`)와, 프로필 칸에 환경 변수 문자열을 넣어 생긴 `Invalid profile property value` 오류도 차례로 겪었다.

## 원인
**확인된 사실**
- `application.properties`는 `spring.config.import=optional:file:.env[.properties]`로 `.env`를 읽는다. 상대 경로라서 **작업 디렉터리 기준**으로 찾는다.
- `.env`는 `back/`에 있다. 루트 프로젝트의 실행 구성에는 작업 디렉터리가 지정돼 있지 않아 기본값 `D:\shop`이 쓰였다. `D:\shop\.env`는 없고, `optional:`이라 경고 없이 건너뛰었다.
- 실행 구성의 작업 디렉터리를 `D:\shop\back`으로 바꾸자 루트 프로젝트에서도 정상 실행됐다.
- 두 프로젝트의 실행 구성은 프로필(`remote`)과 환경 변수가 같았다(비밀번호는 해시로만 비교). 차이는 작업 디렉터리뿐이었다.
- 같은 DB에 접속하는 두 경로가 `.env`의 다른 키를 쓰고 있었다. Docker(`docker-compose.yaml`)는 `CLOUD_DB_USERNAME`/`CLOUD_DB_PASSWORD`, IDE의 `remote` 프로필은 로컬 MySQL용 `DB_USERNAME`/`DB_PASSWORD`를 읽었다.

**확인 안 됨**
- `.env`가 빠졌을 때 정확히 어떤 값이 달라져 거부됐는지(사용자 이름인지 비밀번호인지)는 `.env`를 열어 보지 않아 확인 안 됨.
- 키 불일치(`DB_PASSWORD` 대 `CLOUD_DB_PASSWORD`)가 이번 실패에 직접 영향을 줬는지는 확인 안 됨. 작업 디렉터리 수정 전에 키를 먼저 바꿔 둬서 둘을 따로 검증하지 못했다.

**원인을 좁힌 과정**
1. 가설: 비밀번호가 틀림. `'root'@'localhost'`에서 `'shop_user'@'172.18.0.1'`로 바뀐 걸 보고, 터널을 지나 클라우드 DB까지는 도착한다는 걸 확인했다(172.18.0.1은 VM 안 Docker 네트워크의 게이트웨이).
2. 가설: 비밀번호 출처가 다름. `DB_PASSWORD`에 기본값이 없는데도 placeholder 오류 없이 `using password: YES`가 나와 값은 어디선가 들어온다는 걸 확인했다. Windows 환경 변수에는 없고, 실행 구성에 들어 있었다.
3. compose와 `remote` 프로필을 비교해 서로 다른 키를 읽는다는 걸 찾았다.
4. 같은 코드를 `back`에서 열면 되고 루트에서 열면 안 된다는 점에서 작업 디렉터리를 의심했다. 두 실행 구성(`.idea/workspace.xml`)을 비교해 작업 디렉터리만 다르다는 걸 확인했다.

## 해결
- IntelliJ 실행 구성에서 **Working directory = `D:\shop\back`**으로 지정했다. `./gradlew bootRun`을 `back/`에서 실행하는 것과 같은 조건이 된다.
- `application-remote.properties`를 compose와 같은 키로 맞췄다.
  ```properties
  spring.datasource.username=${CLOUD_DB_USERNAME:shop_user}
  spring.datasource.password=${CLOUD_DB_PASSWORD}
  ```
  `CLOUD_DB_PASSWORD`에는 기본값을 두지 않았다. `.env`를 못 읽으면 DB 오류 대신 placeholder 오류가 바로 나서 원인이 드러난다.
- 검토했다가 버린 방법: `spring.config.import`에 `optional:file:back/.env[.properties]`를 추가하는 방법. 특정 폴더 구조에 맞춘 경로라서 버렸다.

## 결과
- 저장소 루트로 연 IntelliJ에서도 `remote` 프로필로 클라우드 DB에 정상 접속해 서버가 기동됐다.
- IDE와 Docker가 같은 `.env` 키(`CLOUD_DB_*`)로 클라우드 DB에 접속하게 됐다.

## 배운 점
- `optional:file:` 같은 상대 경로 설정은 파일을 못 찾아도 조용히 넘어간다. DB 접속 오류가 나면 비밀번호보다 먼저 **작업 디렉터리와 설정 파일이 실제로 읽혔는지**를 확인한다.
- 같은 자원에 접속하는 경로(IDE, Docker)가 여러 개면 설정 키 이름을 하나로 맞춘다.
- MySQL 오류의 `'user'@'host'`에서 host는 서버가 본 상대 주소다. 터널이나 Docker를 거치면 내 PC IP가 아니다.
