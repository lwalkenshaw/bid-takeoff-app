import { TestBed } from '@angular/core/testing';
import { ItemPatch, TakeoffItem } from './api';
import { ItemEditor } from './item-editor';
import { BLOCKED, item } from './testing';

describe('ItemEditor', () => {
  async function render(value: TakeoffItem, editable = true) {
    const fixture = TestBed.createComponent(ItemEditor);
    fixture.componentRef.setInput('item', value);
    fixture.componentRef.setInput('editable', editable);
    const saved: ItemPatch[] = [];
    const approved: (string | undefined)[] = [];
    const rejected: (string | undefined)[] = [];
    fixture.componentInstance.save.subscribe((p) => saved.push(p));
    fixture.componentInstance.approve.subscribe((n) => approved.push(n));
    fixture.componentInstance.reject.subscribe((n) => rejected.push(n));
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    const button = (label: string) => [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === label) as HTMLButtonElement;
    const type = async (selector: string, value: string) => {
      const input = el.querySelector(selector) as HTMLInputElement;
      input.value = value;
      input.dispatchEvent(new Event('input'));
      await fixture.whenStable();
    };
    return { fixture, el, button, type, saved, approved, rejected };
  }

  it('shows the quote the item was read from and why it was flagged', async () => {
    const { el } = await render(BLOCKED);
    expect(el.querySelector('.quote')?.textContent).toBe('R-2 07 41 13 Panel ridge cap 24 310 LF');
    expect(el.querySelector('.flag')?.textContent).toContain('Blocks approval');
    expect(el.querySelector('.flag')?.textContent).toContain('The quote does not contain 3100.');
  });

  it('approves a clean item directly', async () => {
    const { button, approved } = await render(item());
    button('Approve').click();
    expect(approved).toEqual([undefined]);
  });

  it('will not approve a blocked item until it is corrected or a note is written', async () => {
    const { button, type, approved, el } = await render(BLOCKED);
    expect(button('Approve').disabled).toBe(true);
    expect(el.textContent).toContain('Correct it so the check passes, or write a note');

    await type('input[placeholder^="Why the value is right"]', 'confirmed against drawing A-501');
    expect(button('Approve').disabled).toBe(false);
    button('Approve').click();
    expect(approved).toEqual(['confirmed against drawing A-501']);
  });

  it('sends only the fields that changed, with the note', async () => {
    const { button, type, saved } = await render(BLOCKED);
    expect(button('Save changes').disabled).toBe(true);

    await type('input[type=number]', '310');
    await type('input[placeholder^="Why the value is right"]', 'typo in the model output');
    expect(button('Approve').disabled).toBe(true); // save first
    button('Save changes').click();

    expect(saved).toEqual([{ quantity: 310, note: 'typo in the model output' }]);
  });

  it('an edit that did not clear the flag does not unlock approval by itself', async () => {
    const stillBlocked = { ...BLOCKED, finish: 'Matte', edits: [{ at: '2026-12-01T10:00:00Z', by: 'estimator', field: 'finish', from: 'PVDF', to: 'Matte', note: null }] };
    const { button } = await render(stillBlocked);
    expect(button('Approve').disabled).toBe(true);
  });

  it('allows approval once a correction has cleared the flag, and shows what was changed', async () => {
    const edited = { ...BLOCKED, quantity: 310, flags: [], status: 'READY' as const, edits: [{ at: '2026-12-01T10:00:00Z', by: 'estimator', field: 'quantity', from: 3100, to: 310, note: null }] };
    const { button, el } = await render(edited);
    expect(button('Approve').disabled).toBe(false);
    expect(el.querySelector('.edits')?.textContent).toContain('quantity');
    expect(el.querySelector('.was')?.textContent).toBe('3100');
  });

  it('rejects with the reason given', async () => {
    const { button, type, rejected } = await render(item());
    await type('input[placeholder^="Optional"]', 'by the roofing sub');
    button('Reject').click();
    expect(rejected).toEqual(['by the roofing sub']);
  });

  it('is read-only once the takeoff is approved', async () => {
    const { el, button } = await render(item({ status: 'APPROVED' }), false);
    expect((el.querySelector('fieldset') as HTMLFieldSetElement).disabled).toBe(true);
    expect(button('Approve')).toBeUndefined();
  });

  it('resets the form when another item is selected', async () => {
    const { fixture, el, type } = await render(BLOCKED);
    await type('input[type=number]', '1');
    fixture.componentRef.setInput('item', item());
    await fixture.whenStable();
    expect((el.querySelector('input[type=number]') as HTMLInputElement).value).toBe('12450');
  });
});
