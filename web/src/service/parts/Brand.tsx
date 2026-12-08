import logo from './brand/logo.png';
import logoWhite from './brand/logo-white.png';
import symbol from './brand/symbol.png';
import symbolWhite from './brand/symbol-white.png';

// Garlic 로고와 심벌. 사용자가 고른 로고 그림(docs/design/brand/logo-draft-2.webp)에서 바탕을 빼고 잘라 낸 그림이다.
// 남색 바탕 위에서는 남색 조각을 흰색으로 바꾼 판(light)을 쓴다. 글자 "Garlic"은 그림 안에 있어서 글꼴을 불러오지 않는다.

/** 가로형 로고. 그림의 가로세로 비가 715:160이라 너비는 높이에서 계산한다. */
export function Logo({ tone = 'dark', height = 30 }: { tone?: 'dark' | 'light'; height?: number }) {
  return (
    <img
      className="logo-img"
      src={tone === 'light' ? logoWhite : logo}
      height={height}
      width={Math.round((height * 715) / 160)}
      alt="Garlic"
    />
  );
}

/** 심벌만. 장식이라 alt가 비었다. 뜻은 옆의 글자나 링크 이름이 전한다. */
export function Mark({ size = 32, tone = 'dark' }: { size?: number; tone?: 'dark' | 'light' }) {
  return <img className="mark" src={tone === 'light' ? symbolWhite : symbol} width={size} height={size} alt="" />;
}
