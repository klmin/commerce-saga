import { Button } from "@commerce/ui/button";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";

import { productsByIds } from "@/api/products";
import { ProductList } from "@/components/product-list";
import { useWishes } from "@/hooks/use-wishes";
import type { ProductId } from "@/lib/products";

/** 한 번에 더 보이는 상품 수. 2·3·4 칸 그리드가 모두 채워지는 수 */
const STEP = 24;

/** 찜한 상품 (최근에 찜한 것부터) */
export function WishesPage() {
  const wishes = useWishes();
  return (
    <Page title="찜한 상품" wide>
      <Section title={<h1>찜한 상품</h1>}>
        {wishes.data ? (
          <WishedList current={wishes.data} />
        ) : wishes.isError ? (
          <LoadError error={wishes.error} retry={() => wishes.refetch()} />
        ) : (
          <ListSkeleton rows={4} />
        )}
      </Section>
    </Page>
  );
}

/** 하트를 지워도 화면을 떠날 때까지는 그대로 둔다: 잘못 눌렀으면 다시 누를 수 있다 */
function WishedList({ current }: { current: ProductId[] }) {
  const [ids, setIds] = useState(current);
  const [shown, setShown] = useState(STEP);
  // 앞서 읽어 둔 목록으로 먼저 그린 뒤, 다시 읽어 보니 다른 기기 등에서 찜한 상품이 있으면 앞에 더한다
  const added = current.filter((id) => !ids.includes(id));
  if (added.length > 0) {
    setIds([...added, ...ids]);
  }
  if (ids.length === 0) {
    return (
      <div className="flex flex-col items-start gap-3">
        <p className="text-sm text-muted-foreground">
          찜한 상품이 없습니다. 상품의 하트를 누르면 여기에 모입니다.
        </p>
        <Button variant="outline" size="sm" asChild>
          <Link to="/">상품 보러 가기</Link>
        </Button>
      </div>
    );
  }
  return (
    <div className="flex flex-col gap-4">
      {Array.from({ length: Math.ceil(Math.min(shown, ids.length) / STEP) }, (_, i) => (
        <WishedProducts key={i} ids={ids.slice(i * STEP, (i + 1) * STEP)} />
      ))}
      {shown < ids.length && (
        <Button
          type="button"
          variant="outline"
          className="self-center"
          onClick={() => setShown(shown + STEP)}
        >
          상품 더 보기
        </Button>
      )}
    </div>
  );
}

function WishedProducts({ ids }: { ids: ProductId[] }) {
  const products = useQuery({
    queryKey: ["products", ids],
    queryFn: async () => {
      const found = await productsByIds(ids);
      const items = ids.flatMap((id) => found[id] ?? []);
      if (items.length === 0) {
        throw new Error("상품을 불러오지 못했습니다.");
      }
      return items;
    },
  });
  if (products.isPending) {
    return <ListSkeleton rows={4} />;
  }
  if (products.isError) {
    return <LoadError error={products.error} retry={() => products.refetch()} />;
  }
  return <ProductList products={products.data} />;
}
