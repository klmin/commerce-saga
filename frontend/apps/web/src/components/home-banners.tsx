import { Link } from "react-router";

import { type BannerPost, usePosts } from "@/api/posts";

const TONE: Record<BannerPost["tone"], string> = {
  BLUE: "bg-blue-700 text-white",
  GREEN: "bg-emerald-700 text-white",
  DARK: "bg-zinc-800 text-white",
};

/** 홈 위쪽 배너 (ADR 0059). 곁들임이라 못 읽거나 없으면 자리도 없다 */
export function HomeBanners() {
  const banners = usePosts().data?.filter((post) => post.placement === "HOME_BANNER") ?? [];
  if (banners.length === 0) {
    return null;
  }
  return (
    <ul aria-label="배너" className="flex flex-col gap-3 md:flex-row">
      {banners.map((banner) => (
        <li key={banner.id} className="min-w-0 flex-1">
          <Link
            to={banner.linkPath}
            className={`flex h-full flex-col gap-1 rounded-xl px-6 py-5 break-words hover:opacity-90 ${TONE[banner.tone]}`}
          >
            <span className="text-lg font-semibold">{banner.title}</span>
            {banner.description && <span className="text-sm">{banner.description}</span>}
          </Link>
        </li>
      ))}
    </ul>
  );
}
