import {
  CalendarDays,
  LayoutDashboard,
  Moon,
  Sun,
  Trophy,
} from "lucide-react";
import type { LucideIcon } from "lucide-react";
import { Link, NavLink, Outlet, useLocation } from "react-router";
import { FrameSyncMark } from "./FrameSyncMark";
import { useTheme } from "../../shared/theme/useTheme";

const navigation: { label: string; to: string; icon: LucideIcon; end?: boolean }[] = [
  { label: "Przegląd", to: "/", icon: LayoutDashboard, end: true },
  { label: "Rozgrywki", to: "/competitions", icon: Trophy },
  { label: "Planowanie", to: "/planning", icon: CalendarDays },
  { label: "Terminarz", to: "/schedules", icon: CalendarDays },
];

const titles: Record<string, string> = {
  "/": "Przegląd",
  "/competitions": "Rozgrywki",
  "/planning": "Planowanie",
  "/schedules": "Terminarz",
};

function ThemeButton() {
  const { theme, toggleTheme } = useTheme();
  const nextTheme = theme === "dark" ? "jasny" : "ciemny";
  const Icon = theme === "dark" ? Sun : Moon;

  return (
    <button
      className="theme-toggle"
      type="button"
      onClick={toggleTheme}
      aria-label={`Przełącz na motyw ${nextTheme}`}
      title={`Motyw ${nextTheme}`}
    >
      <Icon size={18} aria-hidden="true" />
    </button>
  );
}

function NavigationLinks({ mobile = false }: { mobile?: boolean }) {
  return (
    <nav
      className={mobile ? "mobile-nav" : "sidebar-nav"}
      aria-label="Nawigacja główna"
    >
      {!mobile && <p className="sidebar-nav__label">OBSZAR ROBOCZY</p>}
      {navigation.map(({ label, to, icon: Icon, end }) => (
        <NavLink
          className={({ isActive }) => `nav-link${isActive ? " nav-link--active" : ""}`}
          end={end}
          key={to}
          to={to}
        >
          <Icon size={18} strokeWidth={1.8} aria-hidden="true" />
          <span>{label}</span>
        </NavLink>
      ))}
    </nav>
  );
}

export function AppLayout() {
  const location = useLocation();
  const title = titles[location.pathname] ?? "FrameSync";

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <Link className="sidebar__brand" to="/" aria-label="FrameSync — strona główna">
          <FrameSyncMark />
          <span className="sidebar__edition">WORKSPACE</span>
        </Link>
        <NavigationLinks />
        <div className="sidebar-note">
          <span className="sidebar-note__indicator" aria-hidden="true" />
          <div>
            <strong>Środowisko demo</strong>
            <span>Fikcyjny sezon · 2027</span>
          </div>
        </div>
        <div className="sidebar__footer">
          <FrameSyncMark compact />
          <span>FS-001 · lokalny workspace</span>
        </div>
      </aside>

      <div className="app-main">
        <header className="topbar">
          <Link className="topbar__brand" to="/" aria-label="FrameSync — strona główna">
            <FrameSyncMark compact />
            <span>FrameSync</span>
          </Link>
          <div className="topbar__breadcrumbs" aria-label="Okruszki nawigacyjne">
            <span>Workspace</span>
            <span aria-hidden="true">/</span>
            <strong>{title}</strong>
          </div>
          <div className="topbar__actions">
            <span className="environment-badge">
              <span aria-hidden="true" />
              Demo lokalne
            </span>
            <ThemeButton />
          </div>
        </header>

        <main className="main-content" id="main-content" tabIndex={-1}>
          <Outlet />
        </main>
      </div>
      <NavigationLinks mobile />
    </div>
  );
}
