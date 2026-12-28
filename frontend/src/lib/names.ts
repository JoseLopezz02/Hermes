// How the backend's codes are written for a person. An unknown code is shown as it comes.

export const ACQUIRERS: Record<string, string> = { REDSYS: 'Redsys' }

export const acquirerName = (code: string) => ACQUIRERS[code] ?? code

const BRANDS: Record<string, string> = {
  VISA: 'Visa',
  MASTERCARD: 'Mastercard',
  AMEX: 'American Express',
  MAESTRO: 'Maestro',
}

export const brandName = (code: string) => BRANDS[code] ?? code
