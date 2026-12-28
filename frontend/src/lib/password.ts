import { t } from '@lingui/core/macro'

/** NIST SP 800-63B-4: 15 characters when the password is the only proof of who signs in. */
const MIN_CHARACTERS = 15
/** Spring Security's BCrypt refuses a longer password. An accented letter takes 2 bytes, an emoji 4. */
const MAX_BYTES = 72

/** Only length counts. Rules such as "one digit and one symbol" make passwords worse, and NIST forbids them. */
export function passwordProblem(password: string): string | null {
  if ([...password].length < MIN_CHARACTERS) return t`Use at least ${MIN_CHARACTERS} characters.`
  if (new TextEncoder().encode(password).length > MAX_BYTES) return t`That password is too long. Use a shorter one.`
  return null
}
