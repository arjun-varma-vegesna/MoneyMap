// Shared by every page: links, the base path on GitHub Pages, and anchor ids.

export const GITHUB_URL = "https://github.com/arjun-varma-vegesna/MoneyMap";

/** Empty list: Money Map is a standalone app. */
export const MI_APPS: Array<{ name: string; pitch: string; site: string; icon: string }> = [];

/** A file in public/, under the site's base path in production. */
export const getAssetPath = (path: string) => {
  const isProd = process.env.NODE_ENV === "production";
  const repoName = process.env.NEXT_PUBLIC_REPO_NAME || "MoneyMap";
  return `${isProd ? `/${repoName}` : ""}${path}`;
};

/** "Look & Feel" → "look-feel": the #anchor of a section or setting. */
export const slug = (s: string) => s.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "");
