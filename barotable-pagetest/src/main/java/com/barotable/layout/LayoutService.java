package com.barotable.layout;

import com.barotable.reservation.ReservationRepository;
import com.barotable.reservation.ReservationStatus;
import com.barotable.reservation.TableUseRepository;
import com.barotable.reservation.WebReservationService;
import com.barotable.store.Store;
import com.barotable.store.StoreRepository;
import com.barotable.store.StoreRuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class LayoutService {

    private static final long STORE_ID = WebReservationService.STORE_ID;
    private static final String[] ZONE_COLORS = {"teal", "slate", "amber", "indigo"};
    private static final Map<FacilityKind, String> FACILITY_LABEL = Map.of(
            FacilityKind.WINDOW, "창문", FacilityKind.WALL, "", FacilityKind.ENTRANCE, "입구",
            FacilityKind.KITCHEN, "주방", FacilityKind.RESTROOM, "화장실", FacilityKind.STAIRS, "계단");
    private static final Map<String, TableShape> SHAPES = Map.of(
            "round", TableShape.ROUND, "rect", TableShape.SQUARE, "bar", TableShape.BAR, "room", TableShape.ROOM);

    private final StoreRepository storeRepository;
    private final StoreRuleRepository ruleRepository;
    private final FloorRepository floorRepository;
    private final ZoneRepository zoneRepository;
    private final DiningTableRepository tableRepository;
    private final FacilityRepository facilityRepository;
    private final ReservationRepository reservationRepository;
    private final TableUseRepository tableUseRepository;

    public record FloorIn(String id, String name, List<ZoneIn> zones, List<FixtureIn> fixtures, List<TableIn> tables) {}
    public record ZoneIn(String id, String name, Double x, Double y, Double w, Double h, Integer minParty, Integer maxParty) {}
    public record FixtureIn(String id, String type, Double x, Double y, Double w, Double h) {}
    public record TableIn(String id, Integer seats, String shape, Double x, Double y, Double w, Double h, Double rotation, String zone, List<String> tags) {}

    public static class BadLayout extends RuntimeException {
        public BadLayout(String message) { super(message); }
    }

    @Transactional
    public List<Map<String, Object>> save(List<FloorIn> input) {
        ruleRepository.findByIdForUpdate(STORE_ID).orElseThrow();
        check(input);

        List<Floor> oldFloors = floorRepository.findByStoreIdOrderBySortOrder(STORE_ID);
        Map<String, Floor> oldFloorById = new HashMap<>();
        for (Floor f : oldFloors) oldFloorById.put("F" + f.getId(), f);
        Map<String, DiningTable> oldTables = new HashMap<>();
        for (DiningTable t : tableRepository.findByFloorStoreId(STORE_ID)) oldTables.put(t.getTableNo(), t);

        Set<String> keepFloorIds = new HashSet<>();
        Set<String> keepNos = new HashSet<>();
        for (FloorIn f : input) {
            keepFloorIds.add(f.id());
            for (TableIn t : f.tables()) keepNos.add(t.id());
        }

        LocalDate today = LocalDate.now();
        for (DiningTable t : oldTables.values()) {
            if (keepNos.contains(t.getTableNo())) continue;
            if (!keepFloorIds.contains("F" + t.getFloor().getId())) {
                if (reservationRepository.existsByTableId(t.getId()) || tableUseRepository.existsByTableId(t.getId()))
                    throw new IllegalStateException("예약 기록이 있는 층은 지울 수 없어요");
            } else if (t.isActive() && (reservationRepository.existsByTableIdAndStatusAndVisitDateGreaterThanEqual(t.getId(), ReservationStatus.BOOKED, today)
                    || !tableUseRepository.findByTableIdAndEndedAtIsNull(t.getId()).isEmpty())) {
                throw new IllegalStateException("예약이 걸린 테이블 " + t.getTableNo() + "은 지울 수 없어요");
            }
        }

        Store store = storeRepository.getReferenceById(STORE_ID);
        List<Zone> goneZones = new ArrayList<>();
        int order = 1;
        for (FloorIn fi : input) {
            Floor floor = oldFloorById.get(fi.id());
            if (floor == null) floor = floorRepository.save(Floor.create(store, fi.name(), order));
            else floor.update(fi.name(), order);
            order++;

            Map<String, Zone> oldZones = new HashMap<>();
            for (Zone z : zoneRepository.findByFloorId(floor.getId())) oldZones.put("z" + z.getId(), z);
            Map<String, Zone> zones = new HashMap<>();
            for (ZoneIn zi : fi.zones()) {
                Zone z = oldZones.remove(zi.id());
                if (z == null) z = Zone.create(floor);
                z.update(zi.name(), zi.minParty(), zi.maxParty(), num(zi.x()), num(zi.y()), num(zi.w()), num(zi.h()));
                zones.put(zi.id(), zoneRepository.save(z));
            }
            goneZones.addAll(oldZones.values());

            facilityRepository.deleteAll(facilityRepository.findByFloorId(floor.getId()));
            for (FixtureIn xi : fi.fixtures())
                facilityRepository.save(Facility.create(floor, FacilityKind.valueOf(xi.type().toUpperCase()), num(xi.x()), num(xi.y()), num(xi.w()), num(xi.h())));

            for (TableIn ti : fi.tables()) {
                DiningTable t = oldTables.get(ti.id());
                if (t == null) t = DiningTable.create(ti.id());
                t.update(floor, ti.zone() == null ? null : zones.get(ti.zone()), ti.seats(), SHAPES.get(ti.shape()), tags(ti.tags()),
                        num(ti.x()), num(ti.y()), num(ti.w()), num(ti.h()), ti.rotation() == null ? 0 : num(ti.rotation()));
                tableRepository.save(t);
            }
        }

        Set<Long> goneZoneIds = new HashSet<>();
        for (Zone z : goneZones) goneZoneIds.add(z.getId());
        for (DiningTable t : oldTables.values()) {
            if (keepNos.contains(t.getTableNo())) continue;
            if (!keepFloorIds.contains("F" + t.getFloor().getId())) {
                tableRepository.delete(t);
                continue;
            }
            if (t.isActive()) t.hide();
            if (t.getZone() != null && goneZoneIds.contains(t.getZone().getId())) t.leaveZone();
        }
        zoneRepository.deleteAll(goneZones);

        for (Floor f : oldFloors) {
            if (keepFloorIds.contains("F" + f.getId())) continue;
            zoneRepository.deleteAll(zoneRepository.findByFloorId(f.getId()));
            facilityRepository.deleteAll(facilityRepository.findByFloorId(f.getId()));
            floorRepository.delete(f);
        }
        return floors();
    }

    private void check(List<FloorIn> input) {
        if (input == null || input.isEmpty()) throw new BadLayout("층이 하나 이상 있어야 해요");
        Set<String> nos = new HashSet<>();
        for (FloorIn f : input) {
            if (f.name() == null || f.name().isBlank() || f.name().length() > 30 || f.name().contains("<") || f.name().contains(">")) throw new BadLayout("층 이름은 1~30자, < > 없이 적어 주세요");
            if (f.zones() == null || f.fixtures() == null || f.tables() == null) throw new BadLayout("좌석도 값이 비어 있어요");
            Set<String> zoneIds = new HashSet<>();
            for (ZoneIn z : f.zones()) {
                if (z.name() == null || z.name().isBlank() || z.name().length() > 30 || z.name().contains("<") || z.name().contains(">")) throw new BadLayout("구역 이름은 1~30자, < > 없이 적어 주세요");
                num(z.x()); num(z.y()); num(z.w()); num(z.h());
                zoneIds.add(z.id());
            }
            for (FixtureIn x : f.fixtures()) {
                if (x.type() == null || Arrays.stream(FacilityKind.values()).noneMatch(k -> k.name().equalsIgnoreCase(x.type())))
                    throw new BadLayout("시설 종류를 다시 확인해 주세요");
                num(x.x()); num(x.y()); num(x.w()); num(x.h());
            }
            for (TableIn t : f.tables()) {
                if (t.id() == null || !t.id().matches("[0-9A-Za-z가-힣-]{1,10}")) throw new BadLayout("테이블 번호는 한글·영문·숫자·하이픈 1~10자로 적어 주세요");
                if (!nos.add(t.id())) throw new BadLayout("테이블 번호 " + t.id() + "가 겹쳐요");
                if (t.seats() == null || t.seats() < 1 || t.seats() > 20) throw new BadLayout("좌석 수는 1~20으로 적어 주세요");
                if (t.shape() == null || !SHAPES.containsKey(t.shape())) throw new BadLayout("테이블 모양을 다시 확인해 주세요");
                num(t.x()); num(t.y()); num(t.w()); num(t.h());
                if (t.rotation() != null) num(t.rotation());
                String tags = tags(t.tags());
                if (tags != null && (tags.length() > 100 || tags.contains("<") || tags.contains(">"))) throw new BadLayout("태그는 모두 합쳐 100자 이하, < > 없이 적어 주세요");
                if (t.zone() != null && !zoneIds.contains(t.zone())) throw new BadLayout("테이블 " + t.id() + "의 구역이 이 층에 없어요");
            }
        }
    }

    private static int num(Double v) {
        if (v == null || v < 0 || v > Integer.MAX_VALUE || v != Math.floor(v)) throw new BadLayout("위치·크기·회전은 0 이상 정수로 적어 주세요");
        return v.intValue();
    }

    private static String tags(List<String> tags) {
        if (tags == null || tags.isEmpty()) return null;
        return String.join(",", tags);
    }

    public List<Map<String, Object>> floors() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Floor f : floorRepository.findByStoreIdOrderBySortOrder(STORE_ID)) {
            Map<String, Object> fm = new LinkedHashMap<>();
            fm.put("id", "F" + f.getId());
            fm.put("name", f.getName());

            List<Map<String, Object>> zones = new ArrayList<>();
            int i = 0;
            for (Zone z : zoneRepository.findByFloorId(f.getId())) {
                Map<String, Object> zm = new LinkedHashMap<>();
                zm.put("id", "z" + z.getId());
                zm.put("name", z.getName());
                zm.put("x", z.getX()); zm.put("y", z.getY()); zm.put("w", z.getW()); zm.put("h", z.getH());
                zm.put("color", ZONE_COLORS[i++ % ZONE_COLORS.length]);
                zm.put("minParty", z.getMinParty());
                zm.put("maxParty", z.getMaxParty());
                zones.add(zm);
            }
            fm.put("zones", zones);

            List<Map<String, Object>> fixtures = new ArrayList<>();
            for (Facility x : facilityRepository.findByFloorId(f.getId())) {
                Map<String, Object> xm = new LinkedHashMap<>();
                xm.put("id", "fx" + x.getId());
                xm.put("type", x.getKind().name().toLowerCase());
                xm.put("label", FACILITY_LABEL.get(x.getKind()));
                xm.put("x", x.getX()); xm.put("y", x.getY()); xm.put("w", x.getW()); xm.put("h", x.getH());
                fixtures.add(xm);
            }
            fm.put("fixtures", fixtures);

            List<Map<String, Object>> tables = new ArrayList<>();
            for (DiningTable t : tableRepository.findByFloorIdAndActiveTrueOrderByTableNo(f.getId())) {
                Map<String, Object> tm = new LinkedHashMap<>();
                tm.put("id", t.getTableNo());
                tm.put("seats", t.getSeats());
                tm.put("shape", switch (t.getShape()) { case ROUND -> "round"; case SQUARE -> "rect"; case BAR -> "bar"; case ROOM -> "room"; });
                tm.put("x", t.getX()); tm.put("y", t.getY()); tm.put("w", t.getW()); tm.put("h", t.getH());
                tm.put("rotation", t.getRotation());
                tm.put("zone", t.getZone() == null ? null : "z" + t.getZone().getId());
                tm.put("tags", t.getTags() == null || t.getTags().isBlank() ? List.of() : Arrays.stream(t.getTags().split(",")).map(String::trim).toList());
                tm.put("combinable", false);
                tables.add(tm);
            }
            fm.put("tables", tables);
            out.add(fm);
        }
        return out;
    }
}
