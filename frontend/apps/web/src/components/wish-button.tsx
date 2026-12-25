import { ApiError, startLogin } from "@commerce/bff/api";
import { useSignedIn } from "@commerce/bff/session";
import { showError } from "@commerce/ui/error-alert";
import { useMutation, useQueryClient } from "@tanstack/react-query";

import { setWish } from "@/api/wishes";
import { useWishes, WISHES } from "@/hooks/use-wishes";
import type { Product, ProductId } from "@/lib/products";

/**
 * 찜 하트 (목록 카드·상세). 누르면 바로 바뀌어 보이고, 실패하면 되돌리고 이유를 알린다.
 * 로그인하지 않았으면 로그인하고 보던 화면으로 돌아온다
 */
export function WishButton({
  product,
  className = "",
}: {
  product: Pick<Product, "id" | "name">;
  className?: string;
}) {
  const queryClient = useQueryClient();
  const signedIn = useSignedIn();
  const wishes = useWishes();
  const wished = (signedIn && wishes.data?.includes(product.id)) || false;
  const toggle = useMutation({
    mutationFn: (next: boolean) => setWish(product.id, next),
    onMutate: async (next) => {
      await queryClient.cancelQueries({ queryKey: WISHES });
      apply(next);
    },
    onError: (e, next) => {
      apply(!next);
      showError(e instanceof ApiError ? e.message : "잠시 뒤 다시 시도해 주세요.");
    },
    onSettled: () => queryClient.invalidateQueries({ queryKey: WISHES }),
  });

  function apply(next: boolean) {
    queryClient.setQueryData<ProductId[]>(WISHES, (ids = []) => {
      const others = ids.filter((id) => id !== product.id);
      return next ? [product.id, ...others] : others;
    });
  }

  return (
    <button
      type="button"
      aria-label={`${product.name} 찜`}
      aria-pressed={wished}
      // 내 찜을 읽기 전에는 무엇으로 바꿀지 모른다
      disabled={toggle.isPending || (signedIn && !wishes.data)}
      onClick={() => (signedIn ? toggle.mutate(!wished) : void startLogin(true))}
      className={`flex size-9 items-center justify-center rounded-full border bg-background/90 shadow-xs transition-colors hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none ${wished ? "text-red-500" : "text-muted-foreground"} ${className}`}
    >
      <svg
        aria-hidden
        viewBox="0 0 24 24"
        className="size-5"
        fill={wished ? "currentColor" : "none"}
        stroke="currentColor"
        strokeWidth={2}
        strokeLinejoin="round"
      >
        <path d="M12 20.5 4.6 13a4.9 4.9 0 0 1 0-6.9 4.8 4.8 0 0 1 6.8 0l.6.6.6-.6a4.8 4.8 0 0 1 6.8 0 4.9 4.9 0 0 1 0 6.9Z" />
      </svg>
    </button>
  );
}
