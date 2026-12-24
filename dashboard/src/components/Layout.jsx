import { useEffect, useRef, useState } from "react";

import { request } from "../api/client";
import Problem from "./Problem";
import ThemeToggle from "./ThemeToggle";

const sections = [
  {
    label: "Monitoring",
    links: [
      { href: "/metrics", label: "Overview" },
      { href: "/analytics", label: "Analytics" },
      { href: "/gateways", label: "Gateways" },
      { href: "/load-tests", label: "Load testing" },
    ],
  },
  {
    label: "Configuration",
    links: [
      { href: "/plans", label: "Plans" },
      { href: "/clients", label: "Clients" },
    ],
  },
];

function currentPath() {
  return window.location.pathname.replace(/\/+$/, "") || "/";
}

function isSectionMatch(path, href) {
  return path === href || path.startsWith(`${href}/`);
}

function nestedPageLabel(path, href) {
  if (href === "/plans" && /^\/plans\/\d+\/policies$/.test(path)) {
    return "Policies";
  }
  if (href === "/clients" && /^\/clients\/\d+\/keys$/.test(path)) {
    return "API keys";
  }
  return null;
}

function breadcrumbItems(path, section, active, nested) {
  if (!section || !active) {
    return [{ label: "Page not found", current: true }];
  }
  if (!nested) {
    return [
      { label: section.label },
      { label: active.label, current: true },
    ];
  }
  return [
    { label: section.label },
    { label: active.label, href: active.href },
    { label: nestedPageLabel(path, active.href) || active.label, current: true },
  ];
}

function SkipLink() {
  return <a className="skip-link" href="#content">Skip to content</a>;
}

function PublicLayout({ children }) {
  return (
    <div className="shell public-shell">
      <SkipLink />
      <header className="top public-top">
        <strong>Rate limiter admin</strong>
        <div className="top-actions">
          <ThemeToggle />
        </div>
      </header>
      <main id="content" tabIndex={-1}>{children}</main>
    </div>
  );
}

export default function Layout({ children, variant = "admin" }) {
  const [error, setError] = useState(null);
  const [menuOpen, setMenuOpen] = useState(false);
  const [loggingOut, setLoggingOut] = useState(false);
  const menuButton = useRef(null);
  const nav = useRef(null);
  const logoutInFlight = useRef(false);
  const path = currentPath();

  const section = sections.find((group) => group.links.some((link) => isSectionMatch(path, link.href)));
  const active = section?.links.find((link) => isSectionMatch(path, link.href));
  const nested = Boolean(active) && path !== active.href;
  const crumbs = breadcrumbItems(path, section, active, nested);

  useEffect(() => {
    if (!menuOpen) {
      return undefined;
    }
    nav.current?.querySelector("a")?.focus();
    function onKeyDown(event) {
      if (event.key === "Escape") {
        setMenuOpen(false);
        menuButton.current?.focus();
      }
    }
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [menuOpen]);

  async function onLogout() {
    if (logoutInFlight.current) {
      return;
    }
    logoutInFlight.current = true;
    setLoggingOut(true);
    setError(null);
    try {
      await request("/logout", { method: "POST" });
      window.location.assign("/");
    } catch (logoutError) {
      logoutInFlight.current = false;
      setLoggingOut(false);
      setError(logoutError);
    }
  }

  if (variant === "public") {
    return <PublicLayout>{children}</PublicLayout>;
  }

  return (
    <div className="shell">
      <SkipLink />
      <aside className="sidebar">
        <div className="brand">
          <strong>Rate limiter admin</strong>
          <button
            type="button"
            className="menu-toggle"
            ref={menuButton}
            aria-expanded={menuOpen}
            aria-controls="primary-navigation"
            onClick={() => setMenuOpen(!menuOpen)}
          >
            Menu
          </button>
        </div>
        <nav
          id="primary-navigation"
          ref={nav}
          className={menuOpen ? "side-nav open" : "side-nav"}
          aria-label="Primary"
        >
          {sections.map((group) => (
            <div className="nav-group" key={group.label}>
              <p className="nav-label">{group.label}</p>
              <ul>
                {group.links.map((link) => {
                  const exact = path === link.href;
                  const parent = !exact && isSectionMatch(path, link.href);
                  return (
                    <li key={link.href}>
                      <a
                        href={link.href}
                        className={parent ? "nav-current" : undefined}
                        aria-current={exact ? "page" : undefined}
                        onClick={() => setMenuOpen(false)}
                      >
                        {link.label}
                      </a>
                    </li>
                  );
                })}
              </ul>
            </div>
          ))}
        </nav>
      </aside>
      <div className="content">
        <header className="top">
          <nav className="crumbs" aria-label="Breadcrumb">
            <ol>
              {crumbs.map((item) => (
                <li key={item.label}>
                  {item.href ? <a href={item.href}>{item.label}</a> : (
                    <span aria-current={item.current ? "page" : undefined}>{item.label}</span>
                  )}
                </li>
              ))}
            </ol>
          </nav>
          <div className="top-actions">
            <ThemeToggle />
            <button type="button" onClick={onLogout} disabled={loggingOut}>
              Log out
            </button>
          </div>
        </header>
        <Problem error={error} />
        <main id="content" tabIndex={-1}>{children}</main>
      </div>
    </div>
  );
}
