import { formatMoney, minorUnits, parseMoney } from './money';

// Lab A01, provided: the money helpers every later lab uses.
describe('A01 money', () => {
  it('knows the minor units of a currency', () => {
    expect(minorUnits('EUR')).toBe(2);
    expect(minorUnits('TND')).toBe(3);
    expect(minorUnits('JPY')).toBe(0);
  });

  it('formats minor units in a locale', () => {
    expect(formatMoney(123456, 'EUR', 'en-US')).toBe('€1,234.56');
    expect(formatMoney(-85000, 'EUR', 'en-US')).toBe('-€850.00');
    expect(formatMoney(5, 'EUR', 'en-US')).toBe('€0.05');
    expect(formatMoney(1234567, 'TND', 'en-US')).toMatch(/1,234\.567/);
    expect(formatMoney(1500, 'JPY', 'en-US')).toBe('¥1,500');
    expect(formatMoney(123456, 'EUR', 'fr-FR')).toMatch(/^1\s234,56\s€$/u);
  });

  it('parses typed amounts into exact minor units', () => {
    expect(parseMoney('1,234.56', 'EUR', 'en-US')).toBe(123456);
    expect(parseMoney('1234.5', 'EUR', 'en-US')).toBe(123450);
    expect(parseMoney('0.29', 'EUR', 'en-US')).toBe(29); // 0.29 * 100 = 28.999999999999996 in floating point
    expect(parseMoney('1 234,56', 'EUR', 'fr-FR')).toBe(123456);
    expect(parseMoney('1234.567', 'TND', 'en-US')).toBe(1234567);
    expect(parseMoney(' 12 ', 'EUR', 'en-US')).toBe(1200);
  });

  it('rejects what is not a positive amount with valid decimals', () => {
    for (const text of ['', 'abc', '12.345', '-5', '0', '0.00', '1.2.3', '1e3', '12,34', '¥15']) {
      expect(parseMoney(text, 'EUR', 'en-US'), text).toBeNull();
    }
    expect(parseMoney('15.5', 'JPY', 'en-US')).toBeNull();
  });
});
