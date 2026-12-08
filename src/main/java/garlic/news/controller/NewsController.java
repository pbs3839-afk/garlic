package garlic.news.controller;

import garlic.auth.Caller;
import garlic.news.dto.NewsRequest;
import garlic.news.dto.NewsResponse;
import garlic.news.service.NewsService;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/p/{project}/claims")
public class NewsController {

	private final NewsService service;

	public NewsController(NewsService service) {
		this.service = service;
	}

	// 지난번 이후 바뀐 항목과 작업 기록을 플러그인에 알려 준다.
	@PostMapping("/news")
	public NewsResponse news(@RequestAttribute(Caller.KEY) Caller caller, @RequestBody(required = false) NewsRequest body) {
		return this.service.news(caller, body);
	}

}
