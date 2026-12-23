package com.dayz.hud

// 카카오내비 SDK 안내 값 → Kivic Tbt. Kivic은 TMAP TurnType/SDI 코드로 그리므로 카카오 코드를 TMAP 코드로 바꾼다.
// SDK 객체는 KakaoNaviActivity에서 숫자·이름으로 풀어 넘긴다 (여기는 JVM 단위 테스트 가능하게 순수 코드)
object KakaoNaviMapping {

    // KNRGCode 값 → TMAP TurnType (androidDoc TurnType 표). 표에 없으면 직진
    private val TURN = buildMap {
        put(0, 11); put(1, 12); put(2, 13); put(3, 14)               // 직진, 좌, 우, 유턴
        put(5, 118); put(6, 117)                                      // 왼쪽 / 오른쪽 도로
        put(7, 106); put(8, 105); put(9, 104)                         // 고속도로 출구 직진·왼쪽·오른쪽
        put(10, 103); put(11, 102); put(12, 101)                      // 고속도로 입구
        put(14, 120); put(15, 119); put(16, 124); put(17, 123)       // 고가 / 지하차도 진입, 옆길
        for (h in 1..12) put(17 + h, 30 + h)                         // n시 방향 (18~29 → 31~42)
        for (h in 1..12) put(29 + h, 130 + h)                        // 로터리 n시 (30~41 → 131~142)
        for (h in 1..12) put(69 + h, 130 + h)                        // 회전교차로 n시 (70~81 → 로터리 표시)
        put(42, 116); put(43, 115); put(44, 114)                      // 도시고속도로 출구
        put(45, 113); put(46, 112); put(47, 111)                      // 도시고속도로 입구
        put(48, 118); put(49, 117)                                    // 고속도로 분기 왼쪽 / 오른쪽
        put(82, 52); put(83, 53)                                      // 왼쪽 / 오른쪽 차선 직진
        put(84, 249); put(85, 249)                                    // 톨게이트, 하이패스
        put(100, 200); put(101, 201); put(1000, 185)                  // 출발, 도착, 경유지
    }

    fun turnCode(rg: Int): Int = TURN[rg] ?: 11

    // KNSafetyCode 이름(접두어 뺀 것) → TMAP nSdiType. 카메라·주요 주의 지점만, 나머지는 HUD에 안 띄움
    private val SDI = mapOf(
        "SignalAndSpeedViolationCamera" to 0, "SignalAndSpeedViolationBackwardCamera" to 0,
        "SpeedViolationCamera" to 1, "SpeedViolationBackwardCamera" to 1,
        "SpeedViolationSectionInCamera" to 2, "SpeedViolationSectionInOnlyCamera" to 2,
        "SpeedViolationSectionInBackwardCamera" to 2, "SpeedViolationSectionInOnlyBackwardCamera" to 2,
        "SpeedViolationSectionOutCamera" to 3, "SpeedViolationSectionOutOnlyCamera" to 3,
        "SpeedViolationSectionOutBackwardCamera" to 3, "SpeedViolationSectionOutOnlyBackwardCamera" to 3,
        "SpeedViolationSection" to 4, "SpeedViolationSectionHalf" to 4,
        "SignalViolationCamera" to 6,
        "MovableSpeedViolationCamera" to 7,
        "BoxedSpeedViolationCamera" to 8,
        "BuslaneViolationCamera" to 9, "BuslaneAndSpeedViolationCamera" to 9,
        "ShoulderLaneViolationCamera" to 11,
        "CutInViolationCamera" to 12,
        "TrafficCollectionCamera" to 13,
        "OverloadViolationCamera" to 15,
        "CargoViolationCamera" to 16,
        "ParkingViolationCamera" to 17,
        "RailroadCrossing" to 19,
        "ChildrenProtectionZone" to 20,
        "Hump" to 22,
        "OldDieselCamera" to 64,
        "LandChangeViolationSectionInCamera" to 65, "LandChangeViolationSectionOutCamera" to 65,
    )

    fun sdiCode(name: String): Int? = SDI[name.removePrefix("KNSafetyCode_")]

    // 경로 선택 한 줄: "1시간 20분 · 95.3km · 통행료 3,400원" (통행료 없으면 "무료")
    fun routeSummary(seconds: Int, meters: Int, cost: Int): String {
        val min = (seconds + 30) / 60
        val time = if (min >= 60) "${min / 60}시간 ${min % 60}분" else "${min}분"
        val dist = if (meters < 1000) "${meters}m" else "%.1fkm".format(meters / 1000.0)
        return "$time · $dist · ${if (cost > 0) "통행료 %,d원".format(cost) else "무료"}"
    }

    // SDK 역지오코딩 결과 (법정동 코드, 시도, 시군구, 동 — 0.1.6 실기기) → "서울시 강서구 발산제1동".
    // 숫자뿐인 코드는 빼고 특별시·광역시·특별자치시는 "시"로 줄임 (차 아이콘 아래 한 줄에 들어가게)
    fun address(parts: List<String?>): String? = parts
        .filterNot { it.isNullOrBlank() || it.all(Char::isDigit) }
        .map { it!!.replace(Regex("(특별자치|특별|광역)시$"), "시") }
        .distinct().joinToString(" ").ifBlank { null }

    // 내 차 아래 글 차례 (현위치 주소 → 목적지 이름 → 목적지 주소 …). 빈 것·앞과 같은 것은 건너뜀. 반환 = items 순번
    fun labelTurn(items: List<String?>, tick: Long): Int? {
        val shown = items.indices.filter { i -> !items[i].isNullOrBlank() && (0 until i).none { items[it] == items[i] } }
        return if (shown.isEmpty()) null else shown[(tick % shown.size).toInt()]
    }

    // ── 폰 TTS 안내 문장 (카카오 음성 대신). null = 그 건은 카카오 음성 그대로 ──
    // SDK 음성 이벤트는 종류(KNVoiceCode)·거리 단계(KNVoiceDist)뿐 → 회전·카메라 내용은 같은 시점 안내 상태(Tbt, rg)에서
    private fun turnWords(rg: Int): String? = when (rg) {
        1 -> "좌회전"; 2 -> "우회전"; 3 -> "유턴"
        5, 48 -> "왼쪽 방향"; 6, 49 -> "오른쪽 방향"
        7, 42 -> "출구로 직진"; 8, 43 -> "왼쪽 출구"; 9, 44 -> "오른쪽 출구"
        10, 45 -> "진입로로 직진"; 11, 46 -> "왼쪽 진입로"; 12, 47 -> "오른쪽 진입로"
        14 -> "고가도로 진입"; 15 -> "지하차도 진입"
        in 18..29 -> "${rg - 17}시 방향"
        in 30..41 -> "로터리에서 ${rg - 29}시 방향"
        in 70..81 -> "회전교차로에서 ${rg - 69}시 방향"
        84 -> "톨게이트"; 85 -> "하이패스 차로"
        1000 -> "경유지"
        else -> null // 직진·모르는 코드
    }

    // TMAP nSdiType(Tbt.safeCode) → 읽을 이름. 표에 없으면 카카오 음성
    private val SAFETY_WORDS = mapOf(
        0 to "신호 과속 단속카메라", 1 to "과속 단속카메라", 2 to "구간단속 시작", 3 to "구간단속 끝", 4 to "구간단속 구간",
        6 to "신호위반 단속카메라", 7 to "이동식 단속 구간", 8 to "과속 단속카메라", 9 to "버스전용차로 단속카메라",
        11 to "갓길 단속카메라", 12 to "끼어들기 단속카메라", 19 to "철길 건널목", 20 to "어린이 보호구역", 22 to "과속방지턱",
    )

    // 읽는 거리: 1km 안은 50m 단위, 넘으면 0.1km 단위 ("300미터", "1.2킬로미터")
    fun spokenDistance(m: Int): String {
        if (m < 950) return "${((m + 25) / 50 * 50).coerceAtLeast(50)}미터"
        val d = (m + 50) / 100 // 0.1km 단위
        return (if (d % 10 == 0) "${d / 10}" else "${d / 10}.${d % 10}") + "킬로미터"
    }

    fun voiceText(code: String, dist: String, t: Tbt?, rg: Int?) = voiceParts(code, dist, t, rg)?.joinToString(" ")

    // 문장을 음성 팩 조각 단위로. 팩에 조각이 다 있으면 이어서 틀고, 아니면 이어 붙인 문장을 폰 TTS로
    fun voiceParts(code: String, dist: String, t: Tbt?, rg: Int?): List<String>? {
        val near = dist.endsWith("Near") || dist.endsWith("AtPos")
        return when (code.removePrefix("KNVoiceCode_")) {
            "Turn" -> {
                if (t == null || rg == null) return null
                val d = "${spokenDistance(t.turnDistance)} 앞"
                if (rg == 101) return if (dist.endsWith("AtPos")) listOf("목적지에 도착했습니다") else listOf(d, "목적지입니다")
                val w = turnWords(rg) ?: return null
                when {
                    near || t.turnDistance <= 0 -> listOf("잠시 후", "${w}입니다")
                    dist.endsWith("Far") && t.turnName.isNotBlank() -> listOf("$d,", "${t.turnName} 방면", "${w}입니다") // 길 이름은 팩에 없음 → TTS
                    else -> listOf(d, "${w}입니다")
                }
            }
            "Safety" -> {
                if (t == null || !t.safe) return null
                val w = SAFETY_WORDS[t.safeCode] ?: return null
                val d = "${spokenDistance(t.safeDistance)} 앞"
                if (t.safeSpeedLimit > 0) listOf(d, "$w,", "제한속도 ${t.safeSpeedLimit}킬로미터입니다") else listOf(d, "${w}입니다")
            }
            "OutOfRoute" -> listOf("경로를 벗어났습니다. 다시 탐색합니다")
            "RouteChanged" -> listOf("새 경로로 안내합니다")
            "EndGuide" -> listOf("목적지에 도착했습니다. 안내를 마칩니다")
            else -> null
        }
    }

    // 음성 팩에 넣을 조각 전부 (docs/voice-pack/clips.txt 와 같아야 함 — 테스트가 확인).
    // ponytail: 거리는 5km까지만. 더 먼 안내·길 이름 든 문장은 폰 TTS
    fun voiceClips(): List<String> {
        val safety = SAFETY_WORDS.values.distinct()
        return (50..5000 step 10).map { "${spokenDistance(it)} 앞" }.distinct() + "잠시 후" +
            ((1..100) + 1000).mapNotNull(::turnWords).distinct().map { "${it}입니다" } + "목적지입니다" +
            safety.map { "$it," } + safety.map { "${it}입니다" } + (20..120 step 10).map { "제한속도 ${it}킬로미터입니다" } +
            listOf("목적지에 도착했습니다", "경로를 벗어났습니다. 다시 탐색합니다", "새 경로로 안내합니다", "목적지에 도착했습니다. 안내를 마칩니다")
    }

    // 차 목록 제목을 한 줄로: 넘치면 말줄임 (AA 줄은 줄 수를 못 정하고 두 줄로 감쌈 — 0.1.13 실차).
    // ponytail: 글자 폭 어림 (한글·기호 1, 영문·숫자·공백 0.55). 실차에서 "★ "+한글 10자가 한 줄 → 12. 차마다 폭이 다르면 max 조정
    const val TITLE_MAX = 12f
    fun oneLine(s: String, max: Float = TITLE_MAX): String {
        fun w(c: Char) = if (c.code < 0x1100 || c == ' ') 0.55f else 1f
        if (s.sumOf { w(it).toDouble() } <= max) return s
        var used = 1f // 말줄임표 자리
        return s.takeWhile { c -> (used + w(c) <= max).also { if (it) used += w(c) } }.trimEnd() + "…"
    }

    // 노면 색깔 유도선: 차로마다 (KNLane_LaneInfo.colorType) → 그 차로의 안내 화살표 색. 유도선 깔린 차로만 (실차: 직진 4차로 중 1·2차로만 분홍).
    // 회전 하나에 붙은 색(KNDirection.laneColor)은 수 km 앞부터 오므로 (실차 4km) 차로 지점 이 거리 안에서만. 색 있는 차로가 없으면 null
    const val LANE_COLOR_RANGE = 500
    private val LANE_COLORS = listOf(0xFFFF5CA8.toInt(), 0xFFA5E05A.toInt(), 0xFF2ECC71.toInt(), 0xFF4FC3F7.toInt()) // 분홍, 연두, 초록, 하늘

    fun laneColors(lanes: List<Lane>, distance: Int): List<Int?>? =
        if (distance > LANE_COLOR_RANGE) null else lanes.map { LANE_COLORS.getOrNull(it.color) }.takeIf { c -> c.any { it != null } }

    // 이 거리 안의 안전 정보만 HUD에 (TMAP showSDI와 비슷하게)
    private const val SDI_RANGE = 1_000

    // code = KNSafetyCode 이름, sectionSpeed = 구간단속 평균속도 (구간 중일 때)
    class Safety(val code: String, val distance: Int, val speedLimit: Int = 0, val sectionSpeed: Int = 0)

    // 구간단속 구간 안 (시작 카메라를 지나 평균 속도가 나올 때부터 끝 카메라까지): 내 평균 속도, 끝까지 거리, 제한속도
    // 끝 카메라가 1km보다 멀어도 구간 내내 보이게 안전 정보(Safety)와 따로 받음
    class Section(val avgSpeed: Int, val remain: Int, val speedLimit: Int)

    // KNLane_LaneInfo 그대로 (왼쪽 차로부터). turn 비트는 TMAP laneTurnInfo와 같다: 1 유턴, 2 좌, 4 좌측, 8 직진, 16 우측, 32 우
    class Lane(
        val turn: Int,
        val pocket: Int = 0,    // 1 좌포켓, 2 우포켓
        val bus: Int = 0,       // 0 아님, 1 중앙, 2 우측 버스전용
        val facility: Int = 0,  // 1 고가, 2 지하
        val highlight: Int = 0, // 안내 차로면 0 아님
        val suggest: Int = 0,   // 1 권장 차로
        val color: Int = -1,    // 노면 유도선 색 (SDK 차로 그림과 같게): -1 없음, 0 분홍, 1 연두, 2 초록, 3 하늘
    )

    class Guide(
        val rg: Int,
        val turnDistance: Int,
        val name: String,
        val nextRg: Int? = null,
        val nextDistance: Int = 0,
        val remainDistance: Int,
        val remainSeconds: Int,
        val speed: Int,
        val safety: Safety? = null,
        val lanes: List<Lane> = emptyList(),
        val laneDistance: Int = 0,
        val section: Section? = null,
    )

    // TMAP laneEtcInfo: 1 좌포켓, 2 우포켓, 4 고가, 8 지하, 64 버스, 0x80 권장
    private fun etc(l: Lane) = (if (l.pocket in 1..2) l.pocket else 0) or
        (if (l.facility == 1) 4 else 0) or (if (l.facility == 2) 8 else 0) or
        (if (l.bus != 0) 64 else 0) or (if (l.suggest == 1) 0x80 else 0)

    fun toTbt(g: Guide): Tbt {
        val s = g.safety?.takeIf { it.distance in 0..SDI_RANGE }
        val sdi = s?.let { sdiCode(it.code) }
        val sec = g.section
        val inSection = sec != null || sdi == 4
        val code = sdi ?: if (sec != null) 4 else null // 가까운 카메라가 없으면 "구간단속 중"으로
        return Tbt(
            speed = g.speed,
            totalDistance = g.remainDistance,
            totalTime = g.remainSeconds.toLong(), // TMAP과 같은 초 단위
            turnDistance = g.turnDistance,
            turnCode = turnCode(g.rg),
            turnName = g.name,
            nextTurnDistance = if (g.nextRg != null) g.nextDistance else 0,
            nextTurnCode = g.nextRg?.let(::turnCode) ?: 0,
            safe = code != null,
            safeCode = code ?: 0,
            safeDistance = if (sdi != null) s!!.distance else sec?.remain ?: 0,
            safeSpeedLimit = (if (sdi != null) s!!.speedLimit else 0).takeIf { it > 0 } ?: sec?.speedLimit ?: 0,
            block = inSection,
            blockDistance = sec?.remain ?: if (inSection) s!!.distance else 0,
            blockSpeed = sec?.avgSpeed ?: if (inSection) s!!.sectionSpeed else 0,
            lane = g.lanes.isNotEmpty(),
            laneDistance = g.laneDistance,
            laneTurnInfo = g.lanes.map { it.turn },
            laneEtc = g.lanes.map(::etc),
            // TMAP처럼 안내 차로는 그 차로의 턴 정보, 아니면 0
            laneAvailable = g.lanes.map { if (it.highlight != 0) it.turn else 0 },
        )
    }

    // 안전운행(경로 없음): 회전·남은 거리 없이 속도·카메라·구간단속만. 회전 0 = 화살표 없음 (네이버 모르는 아이콘과 같게)
    // ponytail: HUD가 회전 0을 어떻게 그리는지 실차 미확인. 이상하면 TMAP 무안내처럼 ENDED + 속도로
    fun safeTbt(g: Guide): Tbt = toTbt(g).copy(
        totalDistance = 0, totalTime = 0, turnDistance = 0, turnCode = 0, turnName = "",
        nextTurnDistance = 0, nextTurnCode = 0, lane = false,
        laneTurnInfo = emptyList(), laneEtc = emptyList(), laneAvailable = emptyList(),
    )
}
