import { useQuery } from "@tanstack/react-query";

import { getVisitors } from "@/api/admin";
import { getSales, net } from "@/api/sales";
import { Stat, Stats } from "@/components/stat";
import { count, won } from "@/lib/format";

/** 관리자 홈의 오늘 숫자. 하나를 못 읽어도 나머지는 보인다. 자세한 것은 통계 화면 */
export function Today() {
  const visitors = useQuery({ queryKey: ["visitors"], queryFn: getVisitors });
  const sales = useQuery({ queryKey: ["sales", "overview"], queryFn: getSales });
  const show = (query: { isPending: boolean }, value: string | undefined) =>
    value ?? (query.isPending ? "…" : "읽지 못함");
  const [yesterday, today] = sales.data?.days.slice(-2) ?? [];
  const [visitedYesterday, visitedToday] = visitors.data?.slice(-2) ?? [];
  return (
    <Stats>
      <Stat
        label="방문자"
        value={show(visitors, visitedToday && `${count(visitedToday.visitors)}명`)}
        note={visitedYesterday && `어제 ${count(visitedYesterday.visitors)}명`}
        testId="today-visitors"
      />
      <Stat
        label="주문"
        value={show(sales, today && `${count(today.orders)}건`)}
        note={yesterday && `어제 ${count(yesterday.orders)}건`}
        testId="today-orders"
      />
      <Stat
        label="매출"
        value={show(sales, today && won(net(today)))}
        note={yesterday && `어제 ${won(net(yesterday))}`}
        testId="today-sales"
      />
    </Stats>
  );
}
