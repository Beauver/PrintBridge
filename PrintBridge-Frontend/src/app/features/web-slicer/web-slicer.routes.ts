import { Routes } from '@angular/router';
import { unsavedEditsGuard } from './editor/unsaved-edits.guard';

/** The web slicer's pages (#108), loaded only when one is opened. */
export const WEB_SLICER_ROUTES: Routes = [
  {
    path: '',
    title: 'Slicer · PrintBridge',
    loadComponent: () => import('./slicer-page/slicer-page').then((m) => m.SlicerPage),
  },
  {
    path: 'drafts/:draftId',
    canDeactivate: [unsavedEditsGuard],
    title: 'Slicer · PrintBridge',
    loadComponent: () => import('./editor/slicer-editor-page').then((m) => m.SlicerEditorPage),
  },
  {
    path: 'requests/:requestId/files/:fileId',
    canDeactivate: [unsavedEditsGuard],
    title: 'Slicer · PrintBridge',
    loadComponent: () => import('./editor/slicer-editor-page').then((m) => m.SlicerEditorPage),
  },
];
