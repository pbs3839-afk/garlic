package garlic.item.controller;

import java.util.List;
import java.util.Map;

import garlic.common.ApiErrors;
import garlic.item.dto.GuardChangeRequest;
import garlic.item.dto.ItemCreateRequest;
import garlic.item.dto.ItemCreateResponse;
import garlic.item.dto.ItemDetailResponse;
import garlic.item.dto.ItemListResponse;
import garlic.item.dto.ItemRetireRequest;
import garlic.item.dto.UnusedRuleDto;
import garlic.item.service.ItemService;
import garlic.login.dto.SignedIn;
import garlic.worklog.dto.SlippedRuleDto;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
@RequestMapping("/api/projects/{key}/items")
public class ItemController {

	private final ItemService service;

	public ItemController(ItemService service) {
		this.service = service;
	}

	// 항목 목록을 상태, 종류, 역할, 검색어로 걸러서 준다.
	@GetMapping
	public ItemListResponse items(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@RequestParam(required = false) String status, @RequestParam(required = false) String kind,
			@RequestParam(required = false) String role, @RequestParam(required = false) String q,
			@RequestParam(required = false) Integer offset, @RequestParam(required = false) Integer limit) {
		return this.service.items(me, key, status, kind, role, q, offset, limit);
	}

	// 최근 30일 안에 같은 지적을 두 번 넘게 받은 지켜야 할 것을 준다. 검사로 바꾸자고 알리는 데 쓴다.
	@GetMapping("/slipped")
	public List<SlippedRuleDto> slipped(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.service.slipped(me, key);
	}

	// 검사가 지키지 않는 글 규칙 가운데 60일 동안 작업 기록에 한 번도 적히지 않은 것을 준다. 지울지 묻는 데 쓴다.
	@GetMapping("/unused")
	public List<UnusedRuleDto> unused(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.service.unused(me, key);
	}

	// 항목 하나를 본문까지 준다.
	@GetMapping("/{id}")
	public ItemDetailResponse item(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id) {
		return this.service.item(me, key, id);
	}

	// 사람이 화면에서 항목을 새로 넣는다.
	@PostMapping
	public ItemCreateResponse add(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@RequestBody ItemCreateRequest request) {
		return this.service.add(me, key, request);
	}

	// 따르는 중인 지켜야 할 것의 지키는 수단(린트, 시험, 훅, 사람 판단)을 정한다. 승인자와 주인만 한다.
	@PostMapping("/{id}/guard")
	public ItemDetailResponse guard(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id, @RequestBody GuardChangeRequest request) {
		return this.service.guard(me, key, id, request);
	}

	// 항목을 폐기하고 대신하는 항목을 연결한다.
	@PostMapping("/{id}/retire")
	public Map<String, Object> retire(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id, @RequestBody ItemRetireRequest request) {
		return this.service.retire(me, key, id, request);
	}

}
