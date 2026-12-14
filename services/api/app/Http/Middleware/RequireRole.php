<?php

namespace App\Http\Middleware;

use Closure;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Cache;

/** Server-side role check on every admin request, plus optional fresh MFA. Roles are re-read each time. */
class RequireRole
{
    public function handle(Request $request, Closure $next, string $roles, string $stepUp = '')
    {
        $user = $request->user();
        if (! $user || ! $user->hasRole(...explode('|', $roles))) {
            return response()->json(['error' => 'forbidden'], 403);
        }
        if ($stepUp === 'mfa' && ! Cache::get('stepup:'.$user->currentAccessToken()->id)) {
            return response()->json(['error' => 'step_up_required'], 401);
        }

        return $next($request);
    }
}
