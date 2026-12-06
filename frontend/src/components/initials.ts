/** Up to two capital letters from a name, e.g. "Kasun Madhusanka" gives "KM". */
export function initials(text: string): string {
  return text
    .split(/[\s_]+/)
    .filter(Boolean)
    .map((word) => word.charAt(0).toUpperCase())
    .join('')
    .slice(0, 2);
}
