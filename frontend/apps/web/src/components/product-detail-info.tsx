import { LoadError } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";

import { getProductDetail } from "@/api/products";
import type { ProductId } from "@/lib/products";

/** 상세 설명과 상품 정보 표 (ADR 0047). 못 읽어도 위의 주문 버튼은 그대로 쓸 수 있고, 내용이 없으면 자리도 없다 */
export function ProductDetailInfo({ productId }: { productId: ProductId }) {
  const detail = useQuery({
    queryKey: ["product-detail", productId],
    queryFn: () => getProductDetail(productId),
  });
  if (detail.isPending) {
    return <ListSkeleton />;
  }
  if (detail.isError) {
    return <LoadError error={detail.error} retry={() => detail.refetch()} />;
  }
  const { body, specs } = detail.data;
  return (
    <>
      {body && (
        <section aria-labelledby="product-body" className="flex flex-col gap-3 border-t pt-6">
          <h2 id="product-body" className="text-lg font-semibold">
            상세 설명
          </h2>
          <p className="max-w-prose leading-relaxed break-words whitespace-pre-line">{body}</p>
        </section>
      )}
      {specs.length > 0 && (
        <section aria-labelledby="product-specs" className="flex flex-col gap-3 border-t pt-6">
          <h2 id="product-specs" className="text-lg font-semibold">
            상품 정보
          </h2>
          <dl className="divide-y rounded-lg border text-sm">
            {specs.map((spec) => (
              <div
                key={spec.name}
                className="grid grid-cols-[7rem_minmax(0,1fr)] sm:grid-cols-[12rem_minmax(0,1fr)]"
              >
                <dt className="bg-muted/50 px-4 py-3 font-medium break-words">{spec.name}</dt>
                <dd className="px-4 py-3 break-words">{spec.value}</dd>
              </div>
            ))}
          </dl>
        </section>
      )}
    </>
  );
}
