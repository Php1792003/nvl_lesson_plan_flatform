package com.school.lessonplan.ai.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.lessonplan.ai.AiJsonUtils;
import com.school.lessonplan.ai.PlanTextExtractor;
import com.school.lessonplan.ai.client.AiClient;
import com.school.lessonplan.ai.dto.ExtractedPlanText;
import com.school.lessonplan.department.DepartmentGroupService;
import com.school.lessonplan.lessonplan.*;
import com.school.lessonplan.security.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Dịch vụ AI Tìm kiếm Ngữ nghĩa trong kho Giáo án mẫu / Yêu thích (⭐) và kho giáo án được phép xem.
 * Kết hợp trích xuất nội dung thực tế từ file DOCX/PDF (có cache theo SHA-256) với khả năng hiểu ngôn ngữ tự nhiên của Gemini.
 */
@Service
public class AiSemanticSearchService {

    private static final Logger log = LoggerFactory.getLogger(AiSemanticSearchService.class);
    private static final int MAX_CANDIDATES_TO_SCAN = 45;
    private static final int EXCERPT_CHARS_PER_PLAN = 850;
    private static final int MAX_CACHE_ENTRIES = 500;

    /**
     * Bản đồ mở rộng từ đồng nghĩa / khái niệm sư phạm dùng cho bộ dự phòng cục bộ khi AI không khả dụng.
     */
    private static final Map<String, List<String>> PEDAGOGICAL_SYNONYMS = Map.ofEntries(
            Map.entry("stem", List.of("stem", "thuc hanh", "thi nghiem", "che tao", "san pham", "du an", "ky thuat", "cong nghe", "ung dung")),
            Map.entry("thi nghiem", List.of("thi nghiem", "thuc hanh", "quan sat", "dung cu", "mau vat", "hoa chat", "do dac", "ket qua")),
            Map.entry("khtn", List.of("khtn", "khtn1", "khtn2", "khtn3", "khoa hoc tu nhien", "vat ly", "hoa hoc", "sinh hoc")),
            Map.entry("du an", List.of("du an", "nhom", "thuyet trinh", "san pham", "bao cao", "hop tac", "trai nghiem")),
            Map.entry("tro choi", List.of("tro choi", "khoi dong", "quiz", "o chu", "ai la trieu phu", "vong quay", "tuong tac")),
            Map.entry("phan hoa", List.of("phan hoa", "muc do", "nhan biet", "thong hieu", "van dung", "hoc sinh yeu", "hoc sinh gioi")),
            Map.entry("nang luc", List.of("nang luc", "pham chat", "tu hoc", "giai quyet van de", "sang tao", "giao tiep", "hop tac")),
            Map.entry("toan", List.of("toan", "hinh hoc", "dai so", "phuong trinh", "ham so", "xac suat", "thong ke")),
            Map.entry("van", List.of("ngu van", "van", "doc hieu", "viet", "noi va nghe", "tho", "truyen", "nghi luan")),
            Map.entry("anh", List.of("tieng anh", "english", "vocabulary", "grammar", "speaking", "listening", "reading", "writing")),
            Map.entry("lsdl", List.of("lich su", "dia ly", "ban do", "luoc do", "su kien", "dia phuong", "di san"))
    );

    private final LessonPlanRepository lessonPlanRepository;
    private final LessonPlanVersionRepository versionRepository;
    private final LessonPlanAccessService accessService;
    private final DepartmentGroupService departmentGroupService;
    private final PlanTextExtractor planTextExtractor;
    private final AiClient aiClient;
    private final ObjectMapper objectMapper;

    // Cache nội dung tóm tắt theo key = versionId + ":" + sha256
    private final Map<String, String> excerptCache = new ConcurrentHashMap<>();

    public AiSemanticSearchService(LessonPlanRepository lessonPlanRepository,
                                   LessonPlanVersionRepository versionRepository,
                                   LessonPlanAccessService accessService,
                                   DepartmentGroupService departmentGroupService,
                                   PlanTextExtractor planTextExtractor,
                                   AiClient aiClient,
                                   ObjectMapper objectMapper) {
        this.lessonPlanRepository = lessonPlanRepository;
        this.versionRepository = versionRepository;
        this.accessService = accessService;
        this.departmentGroupService = departmentGroupService;
        this.planTextExtractor = planTextExtractor;
        this.aiClient = aiClient;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public SemanticSearchResponse search(SemanticSearchRequest req, CurrentUser currentUser) {
        String query = (req != null && req.getQuery() != null) ? req.getQuery().trim() : "";
        String scope = (req != null && "ALL".equalsIgnoreCase(req.getScope())) ? "ALL" : "FAVORITES";
        int maxResults = (req != null && req.getMaxResults() > 0) ? Math.min(req.getMaxResults(), 20) : 10;

        SemanticSearchResponse response = new SemanticSearchResponse();
        response.setQuery(query);
        response.setScope(scope);

        if (query.length() < 2) {
            response.setAiPowered(false);
            response.setAiAnswer("Vui lòng nhập mô tả hoặc câu hỏi tìm kiếm (tối thiểu 2 ký tự).");
            return response;
        }

        // 1. Tải danh sách ứng viên theo đúng phạm vi bảo mật của người dùng
        List<LessonPlan> candidates = loadAuthorizedCandidates(currentUser, scope, req.getDepartmentId(), req.getGrade());
        response.setTotalCandidatesScanned(candidates.size());

        if (candidates.isEmpty()) {
            response.setAiPowered(false);
            response.setAiAnswer("FAVORITES".equals(scope)
                    ? "Chưa có giáo án mẫu / yêu thích (⭐) nào trong phạm vi bạn có quyền xem. Hãy đánh dấu ⭐ các giáo án tiêu biểu hoặc chuyển sang tìm trên toàn bộ giáo án."
                    : "Chưa có giáo án nào trong phạm vi bạn có quyền xem.");
            return response;
        }

        // 2. Bóc tách nhanh trích đoạn văn bản từ phiên bản mới nhất của từng giáo án (có cache)
        List<CandidateDigest> digests = new ArrayList<>();
        for (LessonPlan plan : candidates) {
            String excerpt = extractCachedExcerpt(plan);
            digests.add(new CandidateDigest(plan, excerpt));
        }

        // 3. Gọi Gemini phân tích ngữ nghĩa & xếp hạng
        if (aiClient.isConfigured()) {
            try {
                String systemPrompt = buildSystemPrompt(maxResults);
                String userPrompt = buildUserPrompt(query, scope, digests);
                String rawJson = aiClient.complete(systemPrompt, userPrompt);
                applyAiSearchResult(response, rawJson, digests, maxResults);
                response.setAiPowered(true);
                response.setAiNotice(null);
                return response;
            } catch (Exception e) {
                log.warn("AI semantic search fell back to local semantic matcher: {}", e.getMessage());
                applyLocalFallbackSearch(response, query, digests, maxResults,
                        "Dịch vụ AI Gemini tạm thời gián đoạn (" + e.getMessage() + "). Hệ thống đã tự động dùng bộ đối khớp từ khóa mở rộng trên nội dung giáo án.");
                return response;
            }
        } else {
            applyLocalFallbackSearch(response, query, digests, maxResults,
                    "Chưa cấu hình GEMINI_API_KEY. Đang sử dụng bộ tìm kiếm từ khóa mở rộng trên tiêu đề và nội dung tệp giáo án.");
            return response;
        }
    }

    private List<LessonPlan> loadAuthorizedCandidates(CurrentUser user, String scope, Long departmentId, String grade) {
        if (user == null) return List.of();
        boolean favOnly = "FAVORITES".equals(scope);
        PageRequest limit = PageRequest.of(0, MAX_CANDIDATES_TO_SCAN);

        boolean isAdmin = user.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(a -> a.equals("ROLE_ADMIN"));
        boolean canViewAllFavorites = isAdmin || user.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(a -> a.equals("PLAN_FAVORITE_VIEW"));
        boolean isDeptHead = !isAdmin && departmentGroupService.isDepartmentHead(user);

        List<LessonPlan> raw;
        if (isAdmin) {
            raw = favOnly
                    ? lessonPlanRepository.findAllFavoritesWithDetails(limit)
                    : lessonPlanRepository.findRecentWithDetails(limit);
        } else if (favOnly && canViewAllFavorites) {
            raw = lessonPlanRepository.findAllFavoritesWithDetails(limit);
        } else if (isDeptHead) {
            List<Long> deptIds = departmentGroupService.getAccessibleDepartmentIds(user);
            if (deptIds == null || deptIds.isEmpty()) {
                raw = favOnly
                        ? lessonPlanRepository.findSemanticFavoriteCandidatesForTeacher(user.getId(), limit)
                        : lessonPlanRepository.findSemanticCandidatesForTeacher(user.getId(), limit);
            } else {
                raw = favOnly
                        ? lessonPlanRepository.findSemanticFavoriteCandidatesForDeptHead(user.getId(), deptIds, limit)
                        : lessonPlanRepository.findSemanticCandidatesForDeptHead(user.getId(), deptIds, limit);
            }
        } else {
            raw = favOnly
                    ? lessonPlanRepository.findSemanticFavoriteCandidatesForTeacher(user.getId(), limit)
                    : lessonPlanRepository.findSemanticCandidatesForTeacher(user.getId(), limit);
        }

        // Lọc lại chặt chẽ theo quyền xem (chống IDOR) và bộ lọc phụ (môn học / khối lớp)
        String cleanGrade = (grade != null && !grade.isBlank()) ? grade.trim() : null;
        return raw.stream()
                .filter(p -> accessService.canView(user, p))
                .filter(p -> departmentId == null || (p.getDepartment() != null && departmentId.equals(p.getDepartment().getId())))
                .filter(p -> cleanGrade == null || (p.getGrade() != null && p.getGrade().equalsIgnoreCase(cleanGrade)))
                .limit(MAX_CANDIDATES_TO_SCAN)
                .collect(Collectors.toList());
    }

    private String extractCachedExcerpt(LessonPlan plan) {
        try {
            Optional<LessonPlanVersion> optVer = versionRepository.findCurrentVersion(plan.getId());
            if (optVer.isEmpty()) {
                List<LessonPlanVersion> list = versionRepository.findByPlanIdOrderByVersionNoDesc(plan.getId());
                if (!list.isEmpty()) optVer = Optional.of(list.get(0));
            }
            if (optVer.isEmpty()) {
                return buildMetadataFallbackExcerpt(plan);
            }
            LessonPlanVersion ver = optVer.get();
            if (ver.isFilePurged()) {
                return buildMetadataFallbackExcerpt(plan);
            }

            String cacheKey = ver.getId() + ":" + (ver.getSha256() != null ? ver.getSha256() : "");
            String cached = excerptCache.get(cacheKey);
            if (cached != null) {
                return cached;
            }

            ExtractedPlanText extracted = planTextExtractor.extract(ver);
            String snippet = AiJsonUtils.truncate(extracted.getText(), EXCERPT_CHARS_PER_PLAN);
            if (snippet.isBlank()) {
                snippet = buildMetadataFallbackExcerpt(plan);
            }

            if (excerptCache.size() >= MAX_CACHE_ENTRIES) {
                excerptCache.clear();
            }
            excerptCache.put(cacheKey, snippet);
            return snippet;
        } catch (Exception e) {
            log.debug("Semantic search excerpt extraction fallback for plan {}: {}", plan.getId(), e.getMessage());
            return buildMetadataFallbackExcerpt(plan);
        }
    }

    private String buildMetadataFallbackExcerpt(LessonPlan plan) {
        StringBuilder sb = new StringBuilder();
        if (plan.getDescription() != null && !plan.getDescription().isBlank()) {
            sb.append(AiJsonUtils.truncate(plan.getDescription(), 400));
        }
        return sb.toString();
    }

    private String buildSystemPrompt(int maxResults) {
        return """
                Bạn là Công cụ Tìm kiếm Ngữ nghĩa (Semantic Search Engine) chuyên sâu về giáo án THCS tại Trường THCS Nguyễn Văn Linh (chương trình GDPT 2018).
                Người dùng (Ban Giám Hiệu, Tổ trưởng chuyên môn hoặc Giáo viên) sẽ đặt câu hỏi bằng ngôn ngữ tự nhiên để tìm giáo án phù hợp trong kho giáo án.

                NHIỆM VỤ:
                - Hiểu sâu ý định sư phạm của câu hỏi: môn học (KHTN gồm KHTN/KHTN1/KHTN2/KHTN3/Lý/Hóa/Sinh; Toán-Tin; Văn-GDCD; LSĐL; Tiếng Anh), khối lớp (6, 7, 8, 9), phương pháp dạy học (STEM, thí nghiệm thực hành, dạy học dự án, trò chơi khởi động, phân hóa, phát triển năng lực, ứng dụng CNTT...).
                - Đối chiếu cả TIÊU ĐỀ, METADATA lẫn TRÍCH ĐOẠN NỘI DUNG thực tế của từng giáo án ứng viên.
                - CHỈ chọn các giáo án thực sự phù hợp (điểm liên quan >= 35/100), sắp xếp theo điểm giảm dần, tối đa %d kết quả.
                - Nếu không có giáo án nào phù hợp, trả mảng "matches": [] và giải thích rõ trong "ai_answer".

                Trả về DUY NHẤT một đối tượng JSON hợp lệ:
                {
                  "ai_answer": "Tóm tắt ngắn 1-2 câu về kết quả tìm được cho người dùng.",
                  "matches": [
                    {
                      "plan_id": 123,
                      "relevance_score": 92,
                      "match_reason": "Giải thích ngắn gọn (1-2 câu) vì sao giáo án này khớp ý định tìm kiếm.",
                      "matched_highlights": ["KHTN lớp 8", "Thí nghiệm thực hành", "Tích hợp STEM"]
                    }
                  ]
                }
                """.formatted(maxResults);
    }

    private String buildUserPrompt(String query, String scope, List<CandidateDigest> digests) {
        StringBuilder sb = new StringBuilder();
        sb.append("CÂU HỎI TÌM KIẾM: \"").append(query).append("\"\n");
        sb.append("PHẠM VI: ").append("FAVORITES".equals(scope) ? "Kho giáo án mẫu / Yêu thích (⭐)" : "Tất cả giáo án được phép xem").append("\n\n");
        sb.append("DANH SÁCH GIÁO ÁN ỨNG VIÊN (").append(digests.size()).append(" bài):\n");

        for (CandidateDigest d : digests) {
            LessonPlan p = d.plan;
            String dept = p.getDepartment() != null ? p.getDepartment().getName() : "";
            sb.append(String.format(
                    "---\nID: %d | Tiêu đề: %s | Môn: %s | Khối: %s | Năm học: %s HK%d | Tác giả: %s | Yêu thích: %s\nMô tả: %s\nTrích nội dung: %s\n",
                    p.getId(),
                    safe(p.getTitle()),
                    dept,
                    safe(p.getGrade()),
                    safe(p.getSchoolYear()),
                    p.getSemester(),
                    safe(p.getDisplayOwnerName()),
                    p.isFavorite() ? "Có" : "Không",
                    AiJsonUtils.truncate(p.getDescription(), 200),
                    AiJsonUtils.truncate(d.excerpt, 650)
            ));
        }
        return sb.toString();
    }

    private void applyAiSearchResult(SemanticSearchResponse response, String rawJson,
                                     List<CandidateDigest> digests, int maxResults) throws Exception {
        JsonNode root = AiJsonUtils.parseObject(objectMapper, rawJson);

        Map<Long, CandidateDigest> digestById = digests.stream()
                .collect(Collectors.toMap(d -> d.plan.getId(), d -> d, (a, b) -> a));

        String aiAnswer = AiJsonUtils.text(root, "ai_answer", "aiAnswer", "");
        List<SemanticSearchResponse.SemanticSearchResult> results = new ArrayList<>();

        JsonNode matches = root.has("matches") ? root.get("matches") : root.get("results");
        if (matches != null && matches.isArray()) {
            Set<Long> seen = new HashSet<>();
            for (JsonNode item : matches) {
                long planId = item.has("plan_id") ? item.path("plan_id").asLong(-1) : item.path("planId").asLong(-1);
                CandidateDigest d = digestById.get(planId);
                if (d == null || !seen.add(planId)) continue;

                int score = item.has("relevance_score")
                        ? item.path("relevance_score").asInt(50)
                        : item.path("relevanceScore").asInt(50);
                score = Math.max(0, Math.min(100, score));
                if (score < 30) continue;

                String reason = AiJsonUtils.text(item, "match_reason", "matchReason",
                        "Nội dung giáo án phù hợp với yêu cầu tìm kiếm.");
                List<String> highlights = AiJsonUtils.stringList(item, "matched_highlights", "matchedHighlights");

                results.add(toSearchResult(d, score, reason, highlights));
                if (results.size() >= maxResults) break;
            }
        }

        results.sort(Comparator.comparingInt(SemanticSearchResponse.SemanticSearchResult::getRelevanceScore).reversed());
        response.setResults(results);

        if (aiAnswer.isBlank()) {
            aiAnswer = results.isEmpty()
                    ? "Không tìm thấy giáo án phù hợp với mô tả của bạn trong phạm vi đã chọn."
                    : "AI đã tìm thấy " + results.size() + " giáo án phù hợp nhất trên tổng số " + digests.size() + " giáo án được quét.";
        }
        response.setAiAnswer(aiAnswer);
    }

    private void applyLocalFallbackSearch(SemanticSearchResponse response, String query,
                                          List<CandidateDigest> digests, int maxResults, String notice) {
        response.setAiPowered(false);
        response.setAiNotice(notice);

        String normQuery = AiJsonUtils.normalizeVietnamese(query);
        Set<String> tokens = extractSearchTokens(normQuery);

        // Mở rộng từ đồng nghĩa sư phạm
        Set<String> expandedTerms = new LinkedHashSet<>(tokens);
        for (Map.Entry<String, List<String>> entry : PEDAGOGICAL_SYNONYMS.entrySet()) {
            if (normQuery.contains(entry.getKey())) {
                expandedTerms.addAll(entry.getValue());
            }
        }

        // Nhận diện khối lớp trong câu hỏi (VD: "lop 8", "khoi 8")
        String requestedGrade = null;
        for (String g : List.of("6", "7", "8", "9")) {
            if (normQuery.contains("lop " + g) || normQuery.contains("khoi " + g)) {
                requestedGrade = g;
                break;
            }
        }

        List<SemanticSearchResponse.SemanticSearchResult> scored = new ArrayList<>();
        for (CandidateDigest d : digests) {
            LessonPlan p = d.plan;
            String deptName = p.getDepartment() != null ? p.getDepartment().getName() : "";
            String normTitle = AiJsonUtils.normalizeVietnamese(p.getTitle());
            String normDept = AiJsonUtils.normalizeVietnamese(deptName);
            String normDesc = AiJsonUtils.normalizeVietnamese(p.getDescription());
            String normExcerpt = AiJsonUtils.normalizeVietnamese(d.excerpt);
            String fullCorpus = normTitle + " " + normDept + " " + normDesc + " " + normExcerpt;

            int score = 0;
            List<String> matched = new ArrayList<>();

            if (requestedGrade != null && p.getGrade() != null && p.getGrade().trim().equals(requestedGrade)) {
                score += 25;
                matched.add("Khối " + requestedGrade);
            }

            if (fullCorpus.contains(normQuery)) {
                score += 55;
                matched.add("Khớp cụm từ chính");
            }

            for (String token : tokens) {
                if (token.length() < 2) continue;
                if (normTitle.contains(token)) {
                    score += 18;
                    if (matched.size() < 5) matched.add(token);
                } else if (normDept.contains(token)) {
                    score += 15;
                    if (matched.size() < 5) matched.add(deptName);
                } else if (normDesc.contains(token) || normExcerpt.contains(token)) {
                    score += 12;
                    if (matched.size() < 5) matched.add(token);
                }
            }

            for (String syn : expandedTerms) {
                if (!tokens.contains(syn) && fullCorpus.contains(syn)) {
                    score += 8;
                    if (matched.size() < 5) matched.add(syn);
                }
            }

            if (score >= 20) {
                int clamped = Math.min(98, score);
                String reason = matched.isEmpty()
                        ? "Có liên quan về chủ đề và từ khóa nội dung."
                        : "Khớp nội dung liên quan đến: " + String.join(", ", matched.stream().distinct().toList()) + ".";
                scored.add(toSearchResult(d, clamped, reason, matched.stream().distinct().limit(4).toList()));
            }
        }

        scored.sort(Comparator.comparingInt(SemanticSearchResponse.SemanticSearchResult::getRelevanceScore).reversed());
        List<SemanticSearchResponse.SemanticSearchResult> top = scored.stream().limit(maxResults).toList();
        response.setResults(top);
        response.setAiAnswer(top.isEmpty()
                ? "Không tìm thấy giáo án nào khớp với yêu cầu trong " + digests.size() + " giáo án thuộc phạm vi tìm kiếm."
                : "Tìm thấy " + top.size() + " giáo án phù hợp nhất trên " + digests.size() + " giáo án đã quét.");
    }

    private Set<String> extractSearchTokens(String normQuery) {
        Set<String> stopWords = Set.of("tim", "cac", "giao", "an", "co", "hoac", "va", "cua", "cho", "ve", "la", "trong", "mot", "nhung", "bai", "day", "lop", "khoi");
        Set<String> tokens = new LinkedHashSet<>();
        for (String w : normQuery.split("[^a-z0-9]+")) {
            if (w.length() >= 2 && !stopWords.contains(w)) {
                tokens.add(w);
            }
        }
        return tokens;
    }

    private SemanticSearchResponse.SemanticSearchResult toSearchResult(
            CandidateDigest d, int score, String reason, List<String> highlights) {
        LessonPlan p = d.plan;
        SemanticSearchResponse.SemanticSearchResult r = new SemanticSearchResponse.SemanticSearchResult();
        r.setPlanId(p.getId());
        r.setTitle(p.getTitle());
        r.setDepartmentName(p.getDepartment() != null ? p.getDepartment().getName() : "");
        r.setGrade(p.getGrade());
        r.setSchoolYear(p.getSchoolYear());
        r.setSemester(p.getSemester());
        r.setWeekText(p.getDisplayWeekText());
        r.setOwnerName(p.getDisplayOwnerName());
        r.setFavorite(p.isFavorite());
        r.setCurrentVersionNo(p.getCurrentVersionNo());
        r.setRelevanceScore(score);
        r.setMatchReason(reason);
        r.setMatchedHighlights(highlights);
        r.setContentExcerpt(AiJsonUtils.truncate(d.excerpt, 240));
        return r;
    }

    private String safe(String s) {
        return s != null ? s : "";
    }

    private record CandidateDigest(LessonPlan plan, String excerpt) {}
}
