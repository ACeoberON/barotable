package com.barotable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Iterator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LayoutApiTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired JdbcTemplate jdbc;

    private MockHttpSession staff(String email) throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/staff/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"barotable\"}"))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    private String boot(MockHttpSession s) throws Exception {
        return mvc.perform(get("/api/boot.js?scope=owner").session(s)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private ArrayNode floors(MockHttpSession s) throws Exception {
        String js = boot(s);
        JsonNode db = om.readTree(js.substring("window.BT_DB = ".length(), js.lastIndexOf(';')));
        return (ArrayNode) db.get("floors");
    }

    private void removeTable(ArrayNode floors, String tableNo) {
        for (JsonNode f : floors) {
            Iterator<JsonNode> it = f.get("tables").elements();
            while (it.hasNext()) if (it.next().get("id").asText().equals(tableNo)) it.remove();
        }
    }

    private boolean active(String tableNo) {
        return jdbc.queryForObject("select active from dining_table where table_no = ?", Boolean.class, tableNo);
    }

    @Test
    void 층과_테이블을_추가하면_boot에_나온다() throws Exception {
        MockHttpSession s = staff("owner@example.com");
        ArrayNode floors = floors(s);
        ObjectNode f = floors.addObject();
        f.put("id", "Fnew1");
        f.put("name", "3층");
        ObjectNode z = f.putArray("zones").addObject();
        z.put("id", "z-new1"); z.put("name", "홀"); z.put("x", 30); z.put("y", 36); z.put("w", 800); z.put("h", 520);
        ObjectNode x = f.putArray("fixtures").addObject();
        x.put("id", "fxnew1"); x.put("type", "stairs"); x.put("x", 860); x.put("y", 36); x.put("w", 110); x.put("h", 120);
        ObjectNode t = f.putArray("tables").addObject();
        t.put("id", "T99"); t.put("seats", 4); t.put("shape", "rect");
        t.put("x", 100); t.put("y", 100); t.put("w", 150); t.put("h", 80); t.put("rotation", 45);
        t.put("zone", "z-new1"); t.putArray("tags").add("창가");

        mvc.perform(put("/api/owner/layout").session(s).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(floors)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[" + (floors.size() - 1) + "].name").value("3층"))
                .andExpect(jsonPath("$[" + (floors.size() - 1) + "].tables[0].id").value("T99"))
                .andExpect(jsonPath("$[" + (floors.size() - 1) + "].tables[0].rotation").value(45))
                .andExpect(jsonPath("$[" + (floors.size() - 1) + "].tables[0].zone").value(org.hamcrest.Matchers.matchesPattern("z\\d+")));
        assertThat(boot(s)).contains("\"T99\"");
    }

    @Test
    void 예약_없는_테이블을_빼면_숨김으로_남는다() throws Exception {
        MockHttpSession s = staff("owner@example.com");
        String no = jdbc.queryForObject("""
                select t.table_no from dining_table t join floor f on f.floor_id = t.floor_id
                where f.store_id = 1 and t.active = 1
                  and not exists (select 1 from reservation r where r.table_id = t.table_id)
                  and not exists (select 1 from table_use u where u.table_id = t.table_id)
                order by t.table_no limit 1
                """, String.class);
        ArrayNode floors = floors(s);
        removeTable(floors, no);

        mvc.perform(put("/api/owner/layout").session(s).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(floors)))
                .andExpect(status().isOk());
        assertThat(active(no)).isFalse();
        assertThat(boot(s)).doesNotContain("\"" + no + "\"");
    }

    @Test
    void 예약이_걸린_테이블은_뺄_수_없다() throws Exception {
        MockHttpSession s = staff("owner@example.com");
        Long tableId = jdbc.queryForObject("select table_id from dining_table where table_no = 'T03'", Long.class);
        jdbc.update("""
                insert into reservation (reservation_no, store_id, table_id, guest_name, guest_phone, visit_date, start_time, end_time, party, status)
                values ('LAYOUT-TEST', 1, ?, '시험', '010-0000-0000', ?, '18:00', '19:30', 2, 'BOOKED')
                """, tableId, LocalDate.now().plusDays(1));
        ArrayNode floors = floors(s);
        removeTable(floors, "T03");

        mvc.perform(put("/api/owner/layout").session(s).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(floors)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("예약이 걸린 테이블 T03은 지울 수 없어요"));
        assertThat(active("T03")).isTrue();
    }

    @Test
    void 테이블_번호가_겹치면_400() throws Exception {
        MockHttpSession s = staff("owner@example.com");
        ArrayNode floors = floors(s);
        ObjectNode copy = ((ObjectNode) floors.get(0).get("tables").get(0)).deepCopy();
        ((ArrayNode) floors.get(1).get("tables")).add(copy);

        mvc.perform(put("/api/owner/layout").session(s).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(floors)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 테이블_번호에_꺾쇠가_있으면_저장하지_않는다() throws Exception {
        MockHttpSession s = staff("owner@example.com");
        ArrayNode floors = floors(s);
        ((ObjectNode) floors.get(0).get("tables").get(0)).put("id", "<b>1");

        mvc.perform(put("/api/owner/layout").session(s).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(floors)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("테이블 번호")));
    }

    @Test
    void 로그인하지_않으면_저장할_수_없다() throws Exception {
        mvc.perform(put("/api/owner/layout").contentType(MediaType.APPLICATION_JSON).content("[]"))
                .andExpect(status().isUnauthorized());
    }
}
