import { useSignedIn } from "@commerce/bff/session";
import { useQuery } from "@tanstack/react-query";

import { myWishes } from "@/api/wishes";

export const WISHES = ["wishes"];

/** 내 찜. 로그인하지 않았으면 읽지 않는다 */
export function useWishes() {
  return useQuery({ queryKey: WISHES, queryFn: myWishes, enabled: useSignedIn() });
}
