import type { ButtonHTMLAttributes, ReactNode } from "react";
import { AlertCircle, Check, LoaderCircle, RefreshCw } from "lucide-react";
import { ApiError } from "../api/client";
import { solverStatusLabel } from "../utils/format";

type ButtonVariant = "primary" | "secondary" | "quiet" | "danger";

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant;
  leadingIcon?: ReactNode;
  trailingIcon?: ReactNode;
}

export function Button({
  variant = "primary",
  leadingIcon,
  trailingIcon,
  className = "",
  children,
  ...props
}: ButtonProps) {
  return (
    <button
      className={`inline-flex items-center justify-center gap-2 rounded-xl px-4 py-2.5 text-sm font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 disabled:cursor-not-allowed disabled:opacity-50 button button--${variant} ${className}`}
      {...props}
    >
      {leadingIcon}
      <span>{children}</span>
      {trailingIcon}
    </button>
  );
}

export function PageHeading({
  eyebrow,
  title,
  description,
  actions,
}: {
  eyebrow?: string;
  title: string;
  description?: string;
  actions?: ReactNode;
}) {
  return (
    <header className="page-heading">
      <div>
        {eyebrow && <p className="eyebrow">{eyebrow}</p>}
        <h1>{title}</h1>
        {description && <p className="page-description">{description}</p>}
      </div>
      {actions && <div className="page-heading__actions">{actions}</div>}
    </header>
  );
}

export function SectionHeading({
  title,
  detail,
  action,
}: {
  title: string;
  detail?: string;
  action?: ReactNode;
}) {
  return (
    <div className="section-heading">
      <div>
        <h2>{title}</h2>
        {detail && <p>{detail}</p>}
      </div>
      {action}
    </div>
  );
}

export function Card({
  children,
  className = "",
  as: Element = "section",
}: {
  children: ReactNode;
  className?: string;
  as?: "section" | "article" | "div";
}) {
  return <Element className={`surface-card ${className}`}>{children}</Element>;
}

export function StatusPill({ status }: { status: string }) {
  const tone = status === "OPTIMAL" || status === "FEASIBLE" ? "success" : "muted";
  const label = solverStatusLabel(status);
  return (
    <span className={`status-pill status-pill--${tone}`}>
      <span className="status-pill__dot" aria-hidden="true" />
      {label}
    </span>
  );
}

export function LoadingState({ label = "Wczytywanie danych…" }: { label?: string }) {
  return (
    <div className="state-panel" role="status" aria-live="polite">
      <LoaderCircle className="state-panel__spinner" size={19} aria-hidden="true" />
      <span>{label}</span>
    </div>
  );
}

export function ErrorState({
  error,
  onRetry,
  compact = false,
  title = "Nie udało się wczytać danych",
}: {
  error: unknown;
  onRetry: () => void;
  compact?: boolean;
  title?: string;
}) {
  const message =
    error instanceof ApiError
      ? error.message
      : error instanceof Error
        ? error.message
        : "Wystąpił nieoczekiwany błąd. Spróbuj ponownie.";

  return (
    <div className={`error-panel${compact ? " error-panel--compact" : ""}`} role="alert">
      <div className="error-panel__icon">
        <AlertCircle size={18} aria-hidden="true" />
      </div>
      <div className="error-panel__copy">
        <strong>{title}</strong>
        <p>{message}</p>
      </div>
      <Button
        variant="secondary"
        onClick={onRetry}
        leadingIcon={<RefreshCw size={15} aria-hidden="true" />}
      >
        Spróbuj ponownie
      </Button>
    </div>
  );
}

export function SuccessMark({ label }: { label: string }) {
  return (
    <span className="success-mark">
      <Check size={14} aria-hidden="true" />
      <span>{label}</span>
    </span>
  );
}
