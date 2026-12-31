import { ContactLink, LegalDocument, LegalSection, LegalTable } from "@commerce/ui/legal";

/**
 * 쇼핑몰(Orderly)의 개인정보 처리방침·이용약관. 가입과 로그인은 인증 화면의 글이 다룬다 (ADR 0070).
 * 저장하는 개인정보, 보관 기간, 맡기는 업체가 바뀌면 이 글과 시행일도 함께 고친다
 */
const EFFECTIVE_DATE = "2027년 1월 1일";

export function PrivacyPolicy() {
  return (
    <LegalDocument title="개인정보 처리방침" effectiveDate={EFFECTIVE_DATE}>
      <p>
        Orderly(이하 &quot;서비스&quot;)는 개인이 만든 포트폴리오용 쇼핑 데모입니다. 서비스가 어떤
        개인정보를 왜 받고 언제 지우는지 알려 드립니다.
      </p>

      <LegalSection title="1. 받는 정보와 쓰는 목적">
        <LegalTable
          head={["언제", "받는 정보", "쓰는 목적"]}
          rows={[
            [
              "서비스 이용",
              "주문, 결제 결과, 장바구니, 찜, 리뷰에 누른 도움돼요, 쿠폰, 포인트, 알림 기록",
              "주문 처리와 내역 보기",
            ],
            [
              "리뷰 쓰기",
              "별점, 리뷰 글 (닉네임, 회원 식별값과 함께 누구에게나 공개)",
              "상품을 고르는 다른 이용자에게 보이기",
            ],
            ["접속", "IP 주소", "지나치게 많은 요청 막기, 장애 확인"],
            ["쇼핑몰 방문", "방문 쿠키(무작위 값)", "하루 방문자 수 세기"],
          ]}
        />
        <p>
          로그인은 klmin.dev 계정으로 합니다. 쇼핑몰은 계정에서 회원 식별값, 아이디, 닉네임, 권한을
          받고 이메일과 비밀번호는 받지 않습니다. 계정의 개인정보 처리방침은 로그인 화면 아래에
          있습니다. 이름, 전화번호, 배송지는 받지 않습니다. 광고에 쓰지 않습니다.
        </p>
      </LegalSection>

      <LegalSection title="2. 보관 기간">
        <ul className="list-disc space-y-1 pl-5">
          <li>이용 기록: 삭제를 요청할 때까지. 요청을 받으면 지체 없이 지웁니다</li>
          <li>별점과 리뷰: 직접 지우거나 삭제를 요청할 때까지</li>
          <li>도움돼요: 다시 눌러 취소하거나, 그 리뷰가 지워지거나, 삭제를 요청할 때까지</li>
          <li>부정 이용을 막으려고 세는 횟수(IP 주소 포함): 최대 1시간</li>
          <li>
            방문 쿠키: 그날 자정(한국 시간)까지. 방문자 목록은 만들지 않고, 날짜별 방문자 수를 세는
            통계만 약 13개월 둡니다
          </li>
          <li>
            최근 본 상품: 서버에 저장하지 않고 쓰던 브라우저에만 최근 20개를 둡니다. &quot;모두
            지우기&quot;를 누르거나 브라우저의 사이트 데이터를 지우면 없어집니다
          </li>
          <li>서버 운영 기록: 장애를 확인하는 동안 두고, 서버를 정리할 때 지웁니다</li>
        </ul>
        <p>데모 서비스라 운영을 끝내거나 서버를 새로 만들면 모든 정보를 지웁니다.</p>
      </LegalSection>

      <LegalSection title="3. 맡기는 업체와 국외 이전">
        <p>
          개인정보를 팔거나 다른 곳에 제공하지 않습니다. 서비스 운영에 필요한 일만 아래 국외 업체에
          맡깁니다.
        </p>
        <LegalTable
          head={["업체", "국가", "맡기는 일", "옮기는 정보", "연락처"]}
          rows={[
            [
              "Amazon Web Services, Inc.",
              "일본(도쿄)",
              "서버와 데이터 보관",
              "1번의 모든 정보",
              "aws.amazon.com/contact-us",
            ],
          ]}
        />
        <p>
          이용할 때 암호화된 통신으로 옮기며, 2번의 기간 동안 남습니다. 국외 이전을 원하지 않으면
          가입하지 않거나 삭제를 요청할 수 있습니다. 이 경우 서비스를 쓸 수 없습니다.
        </p>
        <p>
          결제 화면은 토스페이먼츠가 직접 보여 줍니다. 서비스는 주문 번호, 상품 이름, 금액만 보내고,
          카드 번호 같은 결제 정보는 받거나 저장하지 않습니다.
        </p>
      </LegalSection>

      <LegalSection title="4. 쿠키">
        <p>
          로그인을 유지하고 위조된 요청을 막는 쿠키와, 하루 방문자 수를 세는 방문 쿠키를 씁니다.
          방문 쿠키는 무작위 값이라 회원 정보나 IP 주소와 연결하지 않고, 매일 자정에 사라져 여러
          날의 방문을 잇지 않습니다. 광고 쿠키나 다른 회사의 분석 도구는 쓰지 않습니다. 브라우저에서
          쿠키를 막으면 로그인할 수 없습니다.
        </p>
      </LegalSection>

      <LegalSection title="5. 이용자의 권리">
        <p>
          닉네임은 &quot;내 계정&quot;에서 직접 바꿀 수 있습니다. 내 정보를 보거나 고치거나 지우고
          싶으면, 또는 처리를 멈추고 싶으면 가입한 이메일로 <ContactLink /> 에 요청해 주세요.
          본인인지 확인한 뒤 처리합니다.
        </p>
      </LegalSection>

      <LegalSection title="6. 안전 조치">
        <p>
          모든 통신을 암호화(HTTPS)하고, 데이터가 있는 서버는 인터넷에서 바로 접속할 수 없게 둡니다.
        </p>
      </LegalSection>

      <LegalSection title="7. 문의와 변경">
        <p>
          개인정보 보호 담당: Orderly 운영자 (<ContactLink />)
        </p>
        <p>
          다른 기관의 도움이 필요하면 개인정보침해신고센터(국번 없이 118, privacy.kisa.or.kr)에
          문의할 수 있습니다. 내용이 바뀌면 이 페이지에 알립니다.
        </p>
      </LegalSection>
    </LegalDocument>
  );
}

export function TermsOfService() {
  return (
    <LegalDocument title="이용약관" effectiveDate={EFFECTIVE_DATE}>
      <LegalSection title="1. 서비스">
        <p>
          Orderly 는 개인이 만든 포트폴리오용 쇼핑 데모입니다. 상품과 닉네임이 &quot;예시&quot;로
          시작하는 회원의 리뷰는 지어낸 예시입니다. 결제는 테스트라 돈이 나가지 않으며, 실제로
          배송되는 물건도 없습니다.
        </p>
      </LegalSection>
      <LegalSection title="2. 계정">
        <p>
          klmin.dev 계정으로 로그인합니다. 가입과 계정 관리는 로그인 화면 아래에 있는 계정의
          이용약관을 따릅니다.
        </p>
      </LegalSection>
      <LegalSection title="3. 하면 안 되는 일">
        <ul className="list-disc space-y-1 pl-5">
          <li>다른 사람의 계정을 쓰는 일</li>
          <li>서비스를 방해하거나 지나치게 많은 요청을 보내는 일</li>
          <li>허락 없이 보안 취약점을 공격하는 일</li>
        </ul>
        <p>이런 일이 있으면 계정 이용을 막을 수 있습니다.</p>
      </LegalSection>
      <LegalSection title="4. 별점과 리뷰">
        <p>
          상품을 산 회원만 상품마다 하나씩 쓸 수 있고, 닉네임과 함께 누구에게나 보입니다. 직접
          고치거나 지울 수 있습니다. 쓴 글의 책임은 쓴 사람에게 있습니다.
        </p>
        <p>
          욕설, 광고, 다른 사람의 개인정보, 상품과 관계없는 글은 알리지 않고 숨길 수 있습니다. 숨긴
          리뷰에 이의가 있거나 삭제하고 싶으면 <ContactLink /> 로 알려 주세요.
        </p>
      </LegalSection>
      <LegalSection title="5. 변경과 종료">
        <p>
          무료 데모라 예고 없이 멈추거나, 바뀌거나, 끝날 수 있고 저장된 내용이 지워질 수 있습니다.
          중요한 정보를 보관하는 데 쓰지 마세요.
        </p>
      </LegalSection>
      <LegalSection title="6. 책임">
        <p>
          서비스는 있는 그대로 제공합니다. 운영자의 고의나 큰 잘못이 아니면, 무료 데모를 쓰다가 생긴
          손해는 법이 허용하는 범위에서 책임지지 않습니다. 이 약관은 대한민국 법을 따릅니다.
        </p>
      </LegalSection>
      <LegalSection title="7. 그만 쓰기와 문의">
        <p>
          언제든 그만 쓸 수 있습니다. 계정 삭제와 문의는 <ContactLink /> 로 보내 주세요.
        </p>
      </LegalSection>
    </LegalDocument>
  );
}
