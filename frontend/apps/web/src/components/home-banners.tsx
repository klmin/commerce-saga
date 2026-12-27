import { Link } from "react-router";

import { type BannerPost, usePosts } from "@/api/posts";

const TONE: Record<BannerPost["tone"], string> = {
  BLUE: "from-blue-700 to-indigo-600",
  GREEN: "from-emerald-700 to-teal-700",
  DARK: "from-zinc-900 to-zinc-700",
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
            className={`group flex h-full items-center justify-between gap-4 rounded-xl bg-linear-to-r px-6 py-7 text-white shadow-sm md:px-8 md:py-9 ${TONE[banner.tone]}`}
          >
            <span className="flex min-w-0 flex-col gap-1 break-words">
              <span className="text-xl font-bold md:text-2xl">{banner.title}</span>
              {banner.description && <span className="text-sm">{banner.description}</span>}
            </span>
            <span
              aria-hidden
              className="text-2xl transition-transform group-hover:translate-x-1 motion-reduce:transition-none"
            >
              →
            </span>
          </Link>
        </li>
      ))}
    </ul>
  );
}
