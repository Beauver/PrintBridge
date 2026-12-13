import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { NgbActiveModal } from '@ng-bootstrap/ng-bootstrap';
import { of, throwError } from 'rxjs';
import { EditorLayout } from '../../../../core/models/web-slicer.model';
import { CUBE_SCENE, REQUEST } from '../../../../../testing/fixtures';
import { WebSlicerService } from '../../web-slicer.service';
import { baseName, projectName, SendDialog, sendLabelFor } from './send-dialog';

describe('SendDialog', () => {
  const LAYOUT: EditorLayout = {
    plates: CUBE_SCENE.plates,
    objects: [{ buildItem: 0, plate: 1, placement: [], parts: [{ part: 1, slot: 1 }] }],
    slots: [{ type: 'PLA', color: '#FF0000', spoolmanFilamentId: 7 }],
  };
  const modal = { close: vi.fn(), dismiss: vi.fn() };
  const slicer = { sendDraft: vi.fn(), sendFile: vi.fn() };

  function create(): SendDialog {
    const fixture = TestBed.createComponent(SendDialog);
    fixture.detectChanges();
    return fixture.componentInstance;
  }

  beforeEach(() => {
    vi.clearAllMocks();
    slicer.sendDraft.mockReturnValue(of(REQUEST));
    slicer.sendFile.mockReturnValue(of(REQUEST));
    TestBed.configureTestingModule({
      providers: [
        { provide: NgbActiveModal, useValue: modal },
        { provide: WebSlicerService, useValue: slicer },
      ],
    });
  });

  it('sends a draft as a new request named after the file', () => {
    const dialog = create();
    dialog.prepare({ kind: 'draft', draftId: 5 }, 'cube.stl', LAYOUT, 'slice-1', 0);

    expect(dialog['draft']()).toBe(true);
    expect(dialog['name']()).toBe('cube');
    expect(dialog['projectName']()).toBe('cube.3mf');
    expect(dialog['title']()).toBe('Create request');
    expect(dialog['confirmLabel']()).toBe('Create request');
    expect(dialog['canSend']()).toBe(true);

    dialog['setName'](' Edited cube ');
    dialog['setDescription']('  ');
    dialog['setQuantity']('2');
    dialog['send']();

    expect(slicer.sendDraft).toHaveBeenCalledWith(5, {
      name: 'Edited cube',
      description: null,
      quantity: 2,
      layout: LAYOUT,
      sliceId: 'slice-1',
    });
    expect(modal.close).toHaveBeenCalledWith(REQUEST);
  });

  it('keeps a description', () => {
    const dialog = create();
    dialog.prepare({ kind: 'draft', draftId: 5 }, 'cube.stl', LAYOUT, null, 0);
    dialog['setDescription'](' Red please ');
    dialog['send']();

    expect(slicer.sendDraft.mock.calls[0][1].description).toBe('Red please');
    expect(slicer.sendDraft.mock.calls[0][1].sliceId).toBeNull();
  });

  it('only sends a draft with a name and a valid quantity', () => {
    const dialog = create();
    expect(dialog['canSend']()).toBe(false);
    dialog.prepare({ kind: 'draft', draftId: 5 }, 'cube.stl', LAYOUT, null, 0);

    dialog['setName']('  ');
    expect(dialog['canSend']()).toBe(false);
    dialog['setName']('x'.repeat(101));
    expect(dialog['canSend']()).toBe(false);
    dialog['setName']('Cube');
    dialog['setDescription']('x'.repeat(2001));
    expect(dialog['canSend']()).toBe(false);
    dialog['setDescription']('');
    for (const quantity of ['', 'abc', '0', '101', '1.5']) {
      dialog['setQuantity'](quantity);
      expect(dialog['canSend']()).toBe(false);
    }
    dialog['setQuantity']('100');
    expect(dialog['canSend']()).toBe(true);

    dialog['setQuantity']('0');
    dialog['send']();
    expect(slicer.sendDraft).not.toHaveBeenCalled();
  });

  it('adds a request file or replaces it', () => {
    const dialog = create();
    dialog.prepare({ kind: 'requestFile', requestId: 4, fileId: 9 }, 'part.stl', LAYOUT, null, 2);

    expect(dialog['draft']()).toBe(false);
    expect(dialog['title']()).toBe('Save to request');
    expect(dialog['confirmLabel']()).toBe('Save');
    expect(dialog['outsideCount']()).toBe(2);
    expect(dialog['canSend']()).toBe(true);
    dialog['send']();
    expect(slicer.sendFile).toHaveBeenLastCalledWith(4, 9, {
      mode: 'ADD_FILE',
      layout: LAYOUT,
      sliceId: null,
    });

    // Sent: the dialog closes and sends nothing more.
    dialog['send']();
    expect(slicer.sendFile).toHaveBeenCalledTimes(1);

    const replace = create();
    replace.prepare({ kind: 'requestFile', requestId: 4, fileId: 9 }, 'part.stl', LAYOUT, null, 0);
    replace['setMode']('REPLACE_FILE');
    replace['send']();
    expect(slicer.sendFile.mock.lastCall?.[2].mode).toBe('REPLACE_FILE');
  });

  it('shows why sending failed and can be cancelled', () => {
    slicer.sendFile.mockReturnValue(
      throwError(() => {
        return new HttpErrorResponse({
          status: 409,
          error: { message: 'Files can only be changed while the request is submitted' },
        });
      }),
    );
    const dialog = create();
    dialog.prepare({ kind: 'requestFile', requestId: 4, fileId: 9 }, 'part.stl', LAYOUT, null, 0);

    dialog['send']();

    expect(dialog['sending']()).toBe(false);
    expect(dialog['sendError']()).toBe('Files can only be changed while the request is submitted');
    expect(modal.close).not.toHaveBeenCalled();

    dialog['cancel']();
    expect(modal.dismiss).toHaveBeenCalled();
  });

  it('names the project after the file', () => {
    expect(baseName('part.stl')).toBe('part');
    expect(baseName('box.v2.3mf')).toBe('box.v2');
    expect(baseName('.hidden')).toBe('.hidden');
    expect(projectName('noextension')).toBe('noextension.3mf');
    expect(sendLabelFor(null)).toBe('Create request');
  });
});
