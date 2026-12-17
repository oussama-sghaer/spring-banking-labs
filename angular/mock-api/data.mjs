// Synthetic bank data for the Angular labs: fixed seed, invented names, no real people or banks.
const USERS = {
  celine: { username: 'celine', name: 'Celine Schmitt', roles: ['customer'], accounts: ['ACC-000001', 'ACC-000002'] },
  agent: { username: 'agent', name: 'Back Office', roles: ['back-office'], accounts: [] },
};
// Dummy local password for every mock user. Not a secret: the mock API only runs on localhost.
export const MOCK_PASSWORD = 'lab-password';

const COUNTERPARTIES = [
  ['Residence Les Pins', 'Rent'], ['Marche Central', 'Groceries'], ['Electra Energy', 'Electricity'],
  ['Atlas Engineering SA', 'Salary'], ['Cafe de la Gare', 'Coffee'], ['FibreLink Internet', 'Internet'],
  ['Tech Store', 'Laptop'], ['Lea M.', 'Dinner share'], ['Pizzeria Napoli', 'Pizza'], ['AquaNet Water', 'Water bill'],
];

function rng(seed) {
  let s = seed >>> 0;
  return () => ((s = (s * 1664525 + 1013904223) >>> 0) / 2 ** 32);
}

function makeTransactions(accountId, seed, count) {
  const random = rng(seed);
  const start = Date.UTC(2026, 5, 1);
  const items = [];
  for (let i = 1; i <= count; i++) {
    const [counterparty, label] = COUNTERPARTIES[Math.floor(random() * COUNTERPARTIES.length)];
    const credit = label === 'Salary' || label === 'Dinner share';
    const amount = label === 'Rent' ? 85_000 : label === 'Salary' ? 320_000 : 300 + Math.floor(random() * 15_000);
    items.push({
      id: `${accountId}-TX-${String(i).padStart(4, '0')}`,
      bookedAt: new Date(start + Math.floor(random() * 180) * 86_400_000 + i * 60_000).toISOString(),
      amountMinor: credit ? amount : -amount,
      currency: 'EUR',
      counterparty,
      remittanceInfo: `${label} ${counterparty}`,
    });
  }
  // A hostile remittance text, as a real bank feed can carry (lab A03: it must render as text).
  items.push({
    id: `${accountId}-TX-HOSTILE`, bookedAt: new Date(start).toISOString(), amountMinor: -100, currency: 'EUR',
    counterparty: 'Unknown merchant',
    remittanceInfo: '<img src=x onerror="window.__xss=(window.__xss||0)+1"> refund <b>now</b>',
  });
  return items.sort((a, b) => b.bookedAt.localeCompare(a.bookedAt) || b.id.localeCompare(a.id));
}

export const ACCOUNTS = [
  { id: 'ACC-000001', iban: 'FR7630006000011234567890189', name: 'Current account', currency: 'EUR', owner: 'celine' },
  { id: 'ACC-000002', iban: 'FR7630006000011234567890286', name: 'Savings', currency: 'EUR', owner: 'celine' },
  { id: 'ACC-000003', iban: 'DE89370400440532013000', name: 'Business account', currency: 'EUR', owner: 'other' },
];
export const TRANSACTIONS = {
  'ACC-000001': makeTransactions('ACC-000001', 11, 236),
  'ACC-000002': makeTransactions('ACC-000002', 22, 47),
  'ACC-000003': makeTransactions('ACC-000003', 33, 80),
};
// Beneficiaries known to the bank's directory (async validator in lab A02). Valid mod-97 IBANs.
export const BENEFICIARIES = {
  DE89370400440532013000: 'Lukas Becker',
  GB82WEST12345698765432: 'Amelia Clarke',
  FR1420041010050500013M02606: 'Sophie Laurent',
  TN5910006035183598478831: 'Youssef Ben Ali',
};
export const OPENING_BALANCE = { 'ACC-000001': 250_000, 'ACC-000002': 1_200_000, 'ACC-000003': 900_000 };

export function user(username) {
  return USERS[username];
}

export function balanceOf(accountId, payments) {
  const booked = TRANSACTIONS[accountId].reduce((sum, t) => sum + t.amountMinor, 0);
  const paid = [...payments.values()]
    .filter((p) => p.debitAccountId === accountId && p.status !== 'REJECTED' && p.status !== 'CANCELLED')
    .reduce((sum, p) => sum + p.amountMinor, 0);
  return OPENING_BALANCE[accountId] + booked - paid;
}
