package com.rescale.jobs;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class JobApiTest {
    @Autowired JobService service;
    @Autowired JdbcTemplate jdbc;
    MockMvc mvc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void lifecycle() throws Exception {
        var response = mvc.perform(post("/api/jobs/").contentType("application/json")
                        .content("{\"name\":\"  Solver  \"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.name").value("Solver"))
                .andExpect(jsonPath("$.status").value("PENDING")).andReturn().getResponse();
        String path = response.getHeader("Location");
        long id = Long.parseLong(path.substring(path.lastIndexOf('/') + 1));
        var initial = service.get(id);
        assertEquals(initial.createdAt(), initial.updatedAt());
        mvc.perform(patch(path).contentType("application/json").content("{\"status\":\"RUNNING\"}"))
                .andExpect(status().isOk());
        assertTrue(service.get(id).updatedAt().isAfter(initial.updatedAt()));
        mvc.perform(patch(path).contentType("application/json").content("{\"status\":\"PENDING\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
        mvc.perform(get(path)).andExpect(jsonPath("$.status").value("RUNNING"));
        mvc.perform(get(path + "/history")).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].status").value("RUNNING"))
                .andExpect(jsonPath("$[1].status").value("PENDING"));
        mvc.perform(get(path + "/history?limit=1")).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(delete(path)).andExpect(status().isNoContent());
        mvc.perform(get(path)).andExpect(status().isNotFound());
        mvc.perform(get(path + "/history")).andExpect(status().isNotFound());
        assertEquals(0, jdbc.queryForObject("select count(*) from job_statuses where job_id=?", Integer.class, id));
    }

    @Test
    void filtersCurrentStatusAndPagesById() throws Exception {
        var first = service.create("Batch%One");
        var second = service.create("Batch%Two");
        service.create("BatchXThree");
        service.update(service.create("Batch%Four").id(), StatusType.RUNNING);
        String url = "/api/jobs?status=PENDING&limit=1&sort=asc";
        mvc.perform(get(url).param("search", "batch%"))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.nextCursor").value(first.id()));
        mvc.perform(get(url).param("search", "batch%").param("after", Long.toString(first.id())))
                .andExpect(jsonPath("$.items[0].id").value(second.id()))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
        mvc.perform(get("/api/jobs?search=batch&limit=1"))
                .andExpect(jsonPath("$.items[0].status").value("RUNNING"));
    }

    @Test
    void invalidRequests() throws Exception {
        for (String body : new String[]{"{", "{}", "{\"name\":123}", "{\"name\":\"  \"}",
                "{\"name\":\"" + "x".repeat(256) + "\"}"}) {
            mvc.perform(post("/api/jobs").contentType("application/json").content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        }
        for (String query : new String[]{"limit=0", "limit=101", "after=-1", "sort=x", "status=x", "limit=x"}) {
            mvc.perform(get("/api/jobs?" + query)).andExpect(status().isBadRequest());
        }
        mvc.perform(patch("/api/jobs/1").contentType("application/json").content("{\"status\":\"UNKNOWN\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void failedStatusInsertRollsBackJob() {
        // The isolated test database accepts existing rows but rejects new initial statuses.
        jdbc.execute("alter table job_statuses add constraint reject_pending check (status_type <> 'PENDING') not valid");
        try {
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> service.create("Rollback probe"));
            assertEquals(0, jdbc.queryForObject("select count(*) from jobs where name='Rollback probe'", Integer.class));
        } finally {
            jdbc.execute("alter table job_statuses drop constraint reject_pending");
        }
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void summarySeparatesCurrentStateFromRecentChanges() throws Exception {
        var before = service.summary(1);
        var job = service.create("Older failure");
        service.update(job.id(), StatusType.FAILED);
        jdbc.update("update job_statuses set timestamp = timestamp - interval '2 hours' where job_id=?", job.id());
        var recent = service.summary(1);
        assertEquals(before.total() + 1, recent.total());
        assertEquals(before.failed() + 1, recent.failed());
        assertEquals(before.transitions(), recent.transitions());
        assertEquals(before.failedTransitions() + 1, service.summary(3).failedTransitions());
        mvc.perform(get("/api/jobs/summary?hours=0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/jobs/summary?hours=169")).andExpect(status().isBadRequest());
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void compositePagesOrderTiesInBothDirectionsAndRespectDateBounds() throws Exception {
        long a = service.create("SortProbe Zebra").id();
        long b = service.create("SortProbe Alpha:β").id();
        long c = service.create("sortprobe alpha:β").id();
        service.update(a, StatusType.RUNNING);
        service.update(b, StatusType.FAILED);
        service.update(c, StatusType.RUNNING);
        long excluded = service.create("SortProbe Midnight").id();
        jdbc.update("UPDATE jobs SET created_at = '2025-01-01T00:00:00Z' WHERE id in (?, ?)", a, c);
        jdbc.update("UPDATE jobs SET created_at = '2025-01-01T23:59:59.999999Z' WHERE id = ?", b);
        jdbc.update("UPDATE jobs SET created_at = '2025-01-02T00:00:00Z' WHERE id = ?", excluded);

        assertPages("createdAt", List.of(a, c, b));
        assertPages("name", List.of(b, c, a));
        assertPages("status", List.of(b, a, c));
    }

    private void assertPages(String field, List<Long> expected) throws Exception {
        var mapper = new JsonMapper();
        for (String direction : List.of("asc", "desc")) {
            String cursor = null;
            for (long id : direction.equals("asc") ? expected : expected.reversed()) {
                var request = get("/api/jobs").param("limit", "1").param("search", "sortprobe")
                        .param("sortBy", field).param("sort", direction)
                        .param("createdFrom", "2025-01-01T00:00:00Z")
                        .param("createdBefore", "2025-01-02T00:00:00Z");
                if (cursor != null) request.param("after", cursor);
                var result = mvc.perform(request).andExpect(status().isOk()).andReturn();
                var page = mapper.readTree(result.getResponse().getContentAsByteArray());
                assertEquals(id, page.get("items").get(0).get("id").asLong(), field + direction);
                cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").asString();
            }
            assertNull(cursor);
        }
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void nameCursorSurvivesDeletionAndRejectsAnotherOrder() throws Exception {
        var first = service.create("Cursor test A");
        var second = service.create("Cursor test B");
        var result = mvc.perform(get("/api/jobs").param("search", "Cursor test")
                        .param("limit", "1").param("sortBy", "name").param("sort", "asc"))
                .andExpect(status().isOk()).andReturn();
        String cursor = new JsonMapper().readTree(result.getResponse().getContentAsByteArray())
                .get("nextCursor").asString();
        service.delete(first.id());
        mvc.perform(get("/api/jobs").param("search", "Cursor test").param("after", cursor)
                        .param("sortBy", "name").param("sort", "asc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(second.id()));
        mvc.perform(get("/api/jobs").param("sortBy", "name").param("sort", "desc").param("after", cursor))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/jobs").param("sortBy", "status").param("sort", "asc").param("after", cursor))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsInvalidOrdersCursorsAndDateRanges() throws Exception {
        for (String query : List.of("sortBy=invalid", "sortBy=name&after=123", "createdFrom=oops",
                "createdFrom=2025-01-02T00:00:00Z&createdBefore=2025-01-01T00:00:00Z")) {
            mvc.perform(get("/api/jobs?" + query)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void concurrentRequestsCreateOneJobAndAllowOnlyOneTerminalUpdate() throws Exception {
        var key = UUID.randomUUID();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> service.create("Parallel run", key));
            var second = pool.submit(() -> service.create("Parallel run", key));
            var one = first.get(10, TimeUnit.SECONDS);
            var two = second.get(10, TimeUnit.SECONDS);
            assertEquals(one.job(), two.job());
            assertNotEquals(one.created(), two.created());

            long id = one.job().id();
            service.update(id, StatusType.RUNNING);
            var completed = pool.submit(() -> changeStatus(id, "COMPLETED"));
            var failed = pool.submit(() -> changeStatus(id, "FAILED"));
            assertEquals(Set.of(200, 409), Set.of(completed.get(10, TimeUnit.SECONDS), failed.get(10, TimeUnit.SECONDS)));
            assertEquals(3, service.history(id, 10).size());
            assertEquals(service.get(id), service.create("Parallel run", key).job());
        }
    }

    private int changeStatus(long id, String status) throws Exception {
        return mvc.perform(patch("/api/jobs/" + id).contentType("application/json")
                .content("{\"status\":\"" + status + "\"}")).andReturn().getResponse().getStatus();
    }
}
