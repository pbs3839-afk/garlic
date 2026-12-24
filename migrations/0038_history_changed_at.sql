-- 0038_history_changed_at.sql : 소식 훅이 최근 이력을 찾는 인덱스 (MySQL 8.4)
--
-- 메시지마다 도는 훅이 "since 뒤에 바뀐 항목과 할 일"을 묻는다(NewsRepository). changed_at에 인덱스가 없어 모든 프로젝트의
-- 이력을 통째로 훑었다. 이력은 지우지 않아서 계속 느려진다. 묻는 기간이 짧아 changed_at만으로 충분히 좁혀진다.

ALTER TABLE item_history ADD KEY idx_item_history_changed (changed_at);
ALTER TABLE task_history ADD KEY idx_task_history_changed (changed_at);
