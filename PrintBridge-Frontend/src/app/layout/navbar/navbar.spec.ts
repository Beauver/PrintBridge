import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { WebSlicerAccessService } from '../../core/web-slicer/web-slicer-access.service';
import { ALICE } from '../../../testing/fixtures';
import { Navbar } from './navbar';

describe('Navbar', () => {
  let navbar: Navbar;
  let navigate: ReturnType<typeof vi.spyOn>;
  const logout = vi.fn();
  const webSlicer = { available: signal(false), refresh: vi.fn(), clear: vi.fn() };
  const user = signal<typeof ALICE | null>(ALICE);

  beforeEach(() => {
    vi.clearAllMocks();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: { user, isAdmin: signal(false), logout } },
        { provide: WebSlicerAccessService, useValue: webSlicer },
      ],
    });
    user.set(ALICE);
    webSlicer.refresh.mockReturnValue(of(true));
    const fixture = TestBed.createComponent(Navbar);
    navbar = fixture.componentInstance;
    fixture.detectChanges();
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  it('asks whether the web slicer is available for whoever is logged in', () => {
    expect(webSlicer.refresh).toHaveBeenCalledTimes(1);

    user.set(null);
    TestBed.tick();

    expect(webSlicer.clear).toHaveBeenCalled();
  });

  it('opens and closes the mobile menu', () => {
    navbar['toggleMenu']();
    expect(navbar['menuOpen']()).toBe(true);
    navbar['closeMenu']();
    expect(navbar['menuOpen']()).toBe(false);
  });

  it('logs out and goes to the login page', () => {
    logout.mockReturnValue(of(undefined));
    navbar['logout']();
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('goes to the login page even if logout fails', () => {
    logout.mockReturnValue(throwError(() => new Error('offline')));
    navbar['logout']();
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });
});
