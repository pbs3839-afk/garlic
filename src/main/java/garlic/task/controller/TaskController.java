package garlic.task.controller;

import garlic.common.ApiErrors;
import garlic.login.dto.SignedIn;
import garlic.task.dto.TaskChangeRequest;
import garlic.task.dto.TaskCreateRequest;
import garlic.task.dto.TaskListResponse;
import garlic.task.dto.TaskResponse;
import garlic.task.service.TaskService;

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
@RequestMapping("/api/projects/{key}/tasks")
public class TaskController {

	private final TaskService service;

	public TaskController(TaskService service) {
		this.service = service;
	}

	// 할 일 목록을 상태로 걸러서 준다.
	@GetMapping
	public TaskListResponse list(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@RequestParam(required = false) String status) {
		return this.service.list(me, key, status);
	}

	// 할 일을 만든다.
	@PostMapping
	public TaskResponse create(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@RequestBody TaskCreateRequest request) {
		return this.service.create(me, key, request);
	}

	// 할 일을 내가 맡는다.
	@PostMapping("/{id}/take")
	public TaskResponse take(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key, @PathVariable long id,
			@RequestBody TaskChangeRequest request) {
		return this.service.take(me, key, id, request);
	}

	// 맡은 할 일을 내려놓는다.
	@PostMapping("/{id}/release")
	public TaskResponse release(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key, @PathVariable long id,
			@RequestBody TaskChangeRequest request) {
		return this.service.release(me, key, id, request);
	}

	// 할 일을 끝냄으로 닫는다.
	@PostMapping("/{id}/done")
	public TaskResponse done(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key, @PathVariable long id,
			@RequestBody TaskChangeRequest request) {
		return this.service.done(me, key, id, request);
	}

	// 할 일을 하지 않기로 하고 닫는다.
	@PostMapping("/{id}/drop")
	public TaskResponse drop(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key, @PathVariable long id,
			@RequestBody TaskChangeRequest request) {
		return this.service.drop(me, key, id, request);
	}

}
