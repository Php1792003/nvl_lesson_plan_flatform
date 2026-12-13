package com.school.lessonplan.ai.search;

import com.school.lessonplan.ai.AiRateLimiter;
import com.school.lessonplan.ai.dto.ErrorResponse;
import com.school.lessonplan.security.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * REST Controller phục vụ AI Tìm kiếm Ngữ nghĩa cho Ban Giám Hiệu, Tổ trưởng chuyên môn và Giáo viên.
 */
@RestController
@RequestMapping("/api/ai")
public class AiSemanticSearchController {

    private static final Logger log = LoggerFactory.getLogger(AiSemanticSearchController.class);

    private final AiSemanticSearchService semanticSearchService;
    private final AiRateLimiter rateLimiter;

    public AiSemanticSearchController(AiSemanticSearchService semanticSearchService,
                                      AiRateLimiter rateLimiter) {
        this.semanticSearchService = semanticSearchService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/semantic-search")
    public ResponseEntity<?> semanticSearch(
            @RequestBody SemanticSearchRequest request,
            @AuthenticationPrincipal CurrentUser currentUser) {

        if (currentUser == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new ErrorResponse("UNAUTHORIZED", "Vui lòng đăng nhập để sử dụng tìm kiếm AI."));
        }

        if (!rateLimiter.allow("ai-semantic-search", currentUser.getId())) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(new ErrorResponse("RATE_LIMIT_EXCEEDED",
                            "Bạn đang tìm kiếm AI quá nhanh. Vui lòng chờ giây lát rồi thử lại."));
        }

        try {
            SemanticSearchResponse response = semanticSearchService.search(request, currentUser);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("Semantic search failed for user={}: {}", currentUser.getUsername(), e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("SEARCH_ERROR", "Không thể thực hiện tìm kiếm ngữ nghĩa: " + e.getMessage()));
        }
    }
}
