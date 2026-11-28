import { ICON_PATHS, isIconName, type IconName } from '../lib/icons';

export function Icon({ name, className }: { name: IconName | string; className?: string }) {
  const d = isIconName(name) ? ICON_PATHS[name] : ICON_PATHS.dots;
  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={1.8}
      strokeLinecap="round"
      strokeLinejoin="round"
      className={className}
      aria-hidden
    >
      <path d={d} />
    </svg>
  );
}
