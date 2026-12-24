import { TopBar } from '../app/layout/TopBar';
import { PageTitle, useDocumentTitle, type PublicPageMeta } from '../parts/Page';

export const PRIVACY_SINCE = '2026-11-27';

export const PRIVACY_PAGE: PublicPageMeta = {
  title: '개인정보처리방침',
  description: `Garlic이 받는 개인정보와 서버 로그, 쓰는 곳, 맡기는 곳, 쿠키, 보관 기간과 지우는 방법을 적었어요. ${PRIVACY_SINCE}부터 적용해요.`,
};

export const PRIVACY_CONTACT: string | null = 'pbs3839@gmail.com';

const SECTIONS: { title: string; lines: string[] }[] = [
  {
    title: '받는 정보',
    lines: [
      '구글로 로그인할 때 구글 계정의 고유 번호, 메일 주소, 이름을 받아요. 비밀번호는 받지 않아요.',
      '팀원을 초대하면 주인이 적은 상대의 메일 주소와 이름을 초대 기록에 둬요.',
      '프로젝트에 적은 것: 프로젝트 이름, 프로젝트 안에서 쓰는 이름, 항목, 작업 기록, 할 일, 작업 중 표시, 그리고 누가 언제 바꿨는지의 이력이에요.',
      '에이전트를 붙이면 에이전트 프로그램이 스스로 알리는 이름(Claude Code 같은 것)과 마지막으로 부른 때를 적어요.',
      '로그인 세션, 에이전트용 토큰, 초대 링크는 알아볼 수 없게 바꾼 값(해시)만 저장해요.',
      '요청을 보낸 곳의 주소(IP)는 남용을 막는 데 써요. 틀린 횟수는 서버 메모리에만 세고 서버를 다시 띄우면 지워져요. 에이전트 프로그램을 등록하면 그 주소를 등록 기록에 남겨요.',
    ],
  },
  {
    title: '서버 로그',
    lines: [
      '서버 로그는 서버가 한 일과 거절한 일을 적는 기록이에요. 문제를 찾고 남용을 막는 데 써요.',
      '거절한 요청은 보낸 곳의 주소(IP)와 같이 남겨요. 토큰이 없거나 틀린 요청, 모르는 세션 값, 위조 요청 확인에서 거절한 요청, 모르는 초대 링크, 실패하거나 받지 않은 로그인, 에이전트 로그인의 거절이 해당해요. 에이전트 프로그램을 등록할 때도 주소를 남겨요.',
      '로그인, 초대와 수락, 자리 바꾸기와 내보내기, 에이전트 연결과 토큰, 프로젝트 만들기와 설정, 항목과 할 일을 적거나 닫은 일은 계정 번호와 같이 남겨요.',
      '서버 로그에 메일 주소와 이름을 적는 곳은 없어요. 다만 예상하지 못한 오류가 나면 오류 내용을 그대로 남겨서, 거기에 보낸 값이 섞일 수 있어요.',
      '웹 요청마다 남는 접속 기록은 남기지 않아요. 다만 서버가 잠깐 멈춰 답하지 못한 요청은 보낸 곳의 주소(IP)와 요청한 주소를 오류로 남겨요. 초대 링크와 로그인 주소는 이때도 남기지 않아요.',
    ],
  },
  {
    title: '쓰는 곳',
    lines: [
      '로그인, 팀의 프로젝트 기능(제안과 승인, 작업 기록, 할 일), 남용을 막는 데만 써요.',
      '광고에 쓰거나 남에게 팔지 않아요.',
      '프로젝트의 내용은 그 프로젝트의 팀원과 팀원이 붙인 에이전트가 봐요. 서버를 맡은 사람은 운영과 백업을 위해 DB에 들어갈 수 있어요.',
    ],
  },
  {
    title: '맡기는 곳',
    lines: [
      'Google: 로그인을 확인해요.',
      'Amazon Web Services(서울 리전): 서버(EC2)와 그 안의 DB, 서버 로그를 두고, 매일 만드는 DB 백업 파일을 S3에 둬요.',
      '백업이 실패하면 운영 채널(디스코드)에 알림이 가요. 알림에는 시각과 실패 코드만 들어 있어요.',
    ],
  },
  {
    title: '쿠키',
    lines: [
      '로그인을 유지하는 쿠키(기본 7일)를 써요.',
      '잠깐만 쓰는 쿠키도 있어요. 로그인하는 동안(10분), 초대 링크를 연 뒤 초대를 받기까지(하루), 에이전트를 붙이는 동안(10분)이에요.',
      '모든 쿠키는 스크립트가 읽지 못하게(HttpOnly) 두어요. 광고나 방문 분석 쿠키는 쓰지 않아요.',
    ],
  },
  {
    title: '보관과 지우기',
    lines: [
      '계정 정보는 탈퇴할 때까지, 프로젝트의 내용은 프로젝트를 닫아 지울 때까지 둬요.',
      '탈퇴: 내 계정 메뉴에서 탈퇴하면 메일 주소(초대 기록에 남은 것 포함), 이름, 구글 연결을 지우고 로그인 세션, 에이전트 토큰, 프로젝트의 자리를 모두 끊어요. 남긴 항목과 기록은 프로젝트 안에서 쓰던 이름으로 남아요. 초대를 받아 들어왔으면 그 이름은 보통 메일 주소의 앞부분이에요.',
      '초대: 초대받은 사람이 가입하지 않으면 그 메일 주소는 프로젝트를 닫아 지울 때까지 초대 기록에 남아요.',
      '프로젝트 닫기: 주인이 프로젝트 설정에서 닫으면 바로 팀원과 에이전트에게 보이지 않아요. 30일 동안은 되살릴 수 있고, 그 뒤에 서버를 맡은 사람이 지워요.',
      '지운 뒤에도 매일 만드는 백업 파일에 최대 14일 남았다가 지워져요.',
      '에이전트 프로그램의 등록 기록(보낸 곳의 주소 포함)은 지우지 않고 둬요.',
      '서버 로그는 서버, DB, 앞단(Nginx)마다 20MB짜리 파일 5개까지 두고, 넘으면 가장 오래된 것부터 지워요. 그래서 남는 기간은 요청이 얼마나 많은지에 따라 달라요. 새 판을 올리며 서버를 새로 띄우면 그 전 로그도 지워져요.',
    ],
  },
];

export function PrivacyContact({ contact }: { contact: string | null }) {
  return (
    <section aria-labelledby="privacy-contact">
      <h2 id="privacy-contact">연락처</h2>
      {contact ? (
        <p>
          개인정보에 관한 문의와 지우기 요청은 메일(<a href={`mailto:${contact}`}>{contact}</a>)로 보내 주세요.
        </p>
      ) : (
        <p>연락처를 준비하고 있어요. 그 전에는 프로젝트 주인에게 말해 주세요.</p>
      )}
    </section>
  );
}

export function Privacy() {
  useDocumentTitle(PRIVACY_PAGE.title);
  return (
    <>
      <TopBar />
      <main className="page narrow privacy">
        <PageTitle sub={`${PRIVACY_SINCE}부터 적용해요.`}>개인정보처리방침</PageTitle>
        {SECTIONS.map((section) => (
          <section key={section.title} aria-labelledby={`privacy-${section.title}`}>
            <h2 id={`privacy-${section.title}`}>{section.title}</h2>
            <ul>
              {section.lines.map((line) => (
                <li key={line}>{line}</li>
              ))}
            </ul>
          </section>
        ))}
        <PrivacyContact contact={PRIVACY_CONTACT} />
      </main>
    </>
  );
}
