type Props = {
  className?: string;
};

export function BrandIcon({ className = "" }: Props) {
  return (
    <svg
      className={className}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <path d="M3 21V10L12 3l9 7v11" />
      <path d="M10 21v-7a2 2 0 0 1 4 0v7" />
    </svg>
  );
}
