package com.barotable.api;

import com.barotable.layout.LayoutService;
import com.barotable.reservation.Reservation;
import com.barotable.reservation.ReservationRepository;
import com.barotable.reservation.ReservationStatus;
import com.barotable.reservation.WebReservationService;
import com.barotable.store.Store;
import com.barotable.store.StoreRepository;
import com.barotable.store.StoreRule;
import com.barotable.store.StoreRuleRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

/**
 * 화면이 처음 열릴 때 필요한 값(매장, 운영조건, 좌석도, 예약)을 DB에서 읽어
 * "window.BT_DB = {...}" 형태의 스크립트로 내려 준다.
 * static/js/db-sync.js 가 이 값을 하드코딩 데이터(data.js) 위에 덮어써서,
 * 기존 화면 코드는 그대로 두고 DB 값으로 그려지게 한다.
 *
 * scope=owner : 점주 화면용. 예약자 이름·연락처·요청사항까지 포함
 * 그 외(손님 화면) : 빈자리 계산에 필요한 값(테이블·시간·인원·상태)만 포함
 */
@RestController
@RequiredArgsConstructor
public class BootController {

    private static final long STORE_ID = WebReservationService.STORE_ID;

    private final StoreRepository storeRepository;
    private final StoreRuleRepository ruleRepository;
    private final LayoutService layoutService;
    private final ReservationRepository reservationRepository;
    private final ObjectMapper objectMapper;

    @GetMapping(value = "/api/boot.js", produces = "application/javascript;charset=UTF-8")
    @Transactional(readOnly = true)
    public ResponseEntity<String> boot(@RequestParam(defaultValue = "guest") String scope, HttpSession session) throws Exception {
        boolean owner = "owner".equals(scope) && session.getAttribute(StaffApiController.SESSION_KEY) != null;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("store", store());
        out.put("floors", layoutService.floors());
        out.put("reservations", reservations(owner));
        if (owner) out.put("noShowHistory", noShowHistory());
        String js = "window.BT_DB = " + objectMapper.writeValueAsString(out) + ";\n";
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.valueOf("application/javascript;charset=UTF-8")).body(js);
    }

    private Map<String, Object> store() {
        Store s = storeRepository.findById(STORE_ID).orElseThrow();
        StoreRule r = ruleRepository.findById(STORE_ID).orElseThrow();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", s.getName());
        m.put("address", s.getAddress());
        m.put("phone", s.getPhone());
        Map<String, String> hours = new LinkedHashMap<>();
        hours.put("open", hhmm(r.getOpenTime()));
        hours.put("close", hhmm(r.getCloseTime()));
        // 브레이크가 없으면 시작=끝으로 보내 화면에서 '없음'으로 표시
        hours.put("breakStart", r.getBreakStart() == null ? hhmm(r.getCloseTime()) : hhmm(r.getBreakStart()));
        hours.put("breakEnd", r.getBreakEnd() == null ? hhmm(r.getCloseTime()) : hhmm(r.getBreakEnd()));
        m.put("hours", hours);
        m.put("dineMinutes", r.getDineMinutes());
        m.put("minParty", r.getMinParty());
        m.put("maxParty", r.getMaxParty());
        m.put("slotLimit", r.getSlotLimit());
        m.put("allowSeatChoice", r.isSeatChoice());
        m.put("ai", r.getAiMode().name().toLowerCase());
        return m;
    }

    /** 지난 7일부터 앞으로의 예약 */
    private List<Map<String, Object>> reservations(boolean owner) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Reservation r : reservationRepository
                .findByStoreIdAndVisitDateGreaterThanEqualOrderByVisitDateAscStartTimeAsc(STORE_ID, LocalDate.now().minusDays(7))) {
            if (r.getReservationNo().startsWith("DEMO-")) continue;   // DB 확인 화면의 시연 예약은 빼고
            out.add(ApiMaps.reservation(r, owner));
        }
        return out;
    }

    /** 연락처별 노쇼 횟수 중 예약 목록(지난 7일부터)에 없는 것. 화면이 목록 안의 노쇼와 더해 누적 횟수를 만든다 */
    private Map<String, Long> noShowHistory() {
        Map<String, Long> m = new TreeMap<>();
        LocalDate sentFrom = LocalDate.now().minusDays(7);
        for (Reservation r : reservationRepository.findAll()) {
            if (r.getStatus() == ReservationStatus.NO_SHOW && r.getVisitDate().isBefore(sentFrom)) {
                m.put(r.getGuestPhone(), m.getOrDefault(r.getGuestPhone(), 0L) + 1);
            }
        }
        return m;
    }

    private static String hhmm(LocalTime t) { return t == null ? null : String.format("%02d:%02d", t.getHour(), t.getMinute()); }
}
