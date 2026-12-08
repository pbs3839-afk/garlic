-- 0030_project_paths.sql : 프로젝트의 저장소와 "저장소나 폴더 → 파트" 연결 (MySQL 8.4)
-- 에이전트가 brief를 role 없이 부르면 이 둘을 받아, 고치는 경로에 맞는 파트를 스스로 고른다.
--
-- repos      : 이 프로젝트가 쓰는 저장소. 줄마다 하나. 예: github.com/team/game
-- part_paths : 저장소나 폴더와 파트. 줄마다 "경로<TAB>파트 키". 예: game/web/<TAB>frontend
-- 둘 다 주인이 설정 화면에서 고친다. 고치면 project_history에 target 'project', key '#paths'로 남는다.

ALTER TABLE projects
  ADD COLUMN repos      TEXT NULL,
  ADD COLUMN part_paths TEXT NULL;
