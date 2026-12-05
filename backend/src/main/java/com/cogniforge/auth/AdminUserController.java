package com.cogniforge.auth;

import com.cogniforge.common.Paging;
import com.cogniforge.auth.AuthDtos.AdminUserView;
import com.cogniforge.auth.AuthDtos.CreateUserRequest;
import com.cogniforge.auth.AuthDtos.InvitationResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

// Access is enforced in SecurityConfig: IT_ADMINISTRATOR only.
@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

    private final AuthService authService;

    @GetMapping
    public List<AdminUserView> list(@RequestParam(required = false) Integer limit,
                                    @RequestParam(required = false) Integer offset) {
        return authService.listUsers(Paging.of(limit, offset));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public InvitationResponse create(@Valid @RequestBody CreateUserRequest request) {
        return authService.invite(request);
    }

    @PostMapping("/{id}/deactivate")
    public AdminUserView deactivate(@PathVariable long id, Authentication auth) {
        return authService.deactivate(id, auth.getName());
    }

    @PostMapping("/{id}/activate")
    public AdminUserView activate(@PathVariable long id) {
        return authService.reactivate(id);
    }
}
