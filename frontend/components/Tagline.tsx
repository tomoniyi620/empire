/** Empire's tagline, used as the footer line on the website, in the apps and on every document. */
export const TAGLINE = 'Powering Progress. Moving Possibilities. Building Legacies.'

/**
 * The tagline as a footer line.
 * - doc: for printed documents and PDFs (a thin gold rule, then the line in navy).
 * - app: a quiet line at the bottom of an app screen.
 * - dark: on a navy background (website footer).
 */
export default function Tagline({ variant = 'doc', className = '' }: { variant?: 'doc' | 'app' | 'dark'; className?: string }) {
  if (variant === 'dark') {
    return <p className={`font-heading font-semibold tracking-wide text-empire-gold ${className}`}>{TAGLINE}</p>
  }
  if (variant === 'app') {
    return <p className={`text-center text-[11px] font-medium tracking-wide text-gray-400 print:hidden ${className}`}>{TAGLINE}</p>
  }
  return (
    <div className={`mt-8 border-t border-empire-gold/60 pt-2 text-center text-[11px] font-semibold tracking-wide text-empire-navy ${className}`}>
      {TAGLINE}
    </div>
  )
}
