import { shortId } from "@commerce/bff/short-id";
import { useQuery } from "@tanstack/react-query";

import { nicknames, productNames } from "@/api/sales";

type Lookup = (ids: readonly string[]) => Promise<Record<string, string>>;

/** 통계는 id 로만 온다. 이름을 못 읽어도 표는 그대로 보이고 이름 자리에 짧은 id 가 나온다 */
function useNames(kind: string, ids: readonly string[], lookup: Lookup): (id: string) => string {
  const unique = [...new Set(ids)].sort();
  const names = useQuery({
    queryKey: ["names", kind, unique],
    queryFn: () => lookup(unique),
    enabled: unique.length > 0,
  });
  return (id) => names.data?.[id] ?? `${kind} #${shortId(id)}`;
}

export const useCustomerNames = (ids: readonly string[]) => useNames("회원", ids, nicknames);

export const useProductNames = (ids: readonly string[]) => useNames("상품", ids, productNames);
