import { Component, effect, inject, signal, untracked } from '@angular/core';
import { Router, RouterLink, RouterLinkActive } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { WebSlicerAccessService } from '../../core/web-slicer/web-slicer-access.service';

@Component({
  selector: 'app-navbar',
  imports: [RouterLink, RouterLinkActive],
  templateUrl: './navbar.html',
})
export class Navbar {
  protected readonly auth = inject(AuthService);
  protected readonly webSlicer = inject(WebSlicerAccessService);
  private readonly router = inject(Router);

  constructor() {
    // Whether the Slicer link shows (#108) depends on who is logged in.
    effect(() => {
      const user = this.auth.user();
      untracked(() => {
        if (user) {
          this.webSlicer.refresh().subscribe();
        } else {
          this.webSlicer.clear();
        }
      });
    });
  }

  /** Mobile menu state (Bootstrap's collapse JS is not used). */
  protected readonly menuOpen = signal(false);

  protected toggleMenu(): void {
    this.menuOpen.update((open) => !open);
  }

  protected closeMenu(): void {
    this.menuOpen.set(false);
  }

  protected logout(): void {
    this.auth.logout().subscribe({
      complete: () => void this.router.navigate(['/login']),
      error: () => void this.router.navigate(['/login']),
    });
  }
}
