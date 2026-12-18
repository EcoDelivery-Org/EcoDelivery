package pt.ua.tqs.ecodelivery.security;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.tqs.ecodelivery.security.dto.SecurityDtos.CreateUserAccountRequest;
import pt.ua.tqs.ecodelivery.security.dto.SecurityDtos.UpdateUserAccountRequest;
import pt.ua.tqs.ecodelivery.security.dto.SecurityDtos.UserAccountResponse;

@RestController
@RequestMapping("/api/admin/users")
@ConditionalOnProperty(name = "ecodelivery.security.enabled", havingValue = "true")
public class AdminUserController {

    private final UserAccountService userAccountService;

    public AdminUserController(UserAccountService userAccountService) {
        this.userAccountService = userAccountService;
    }

    @GetMapping
    public List<UserAccountResponse> list() {
        return userAccountService.listAccounts();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserAccountResponse create(@Valid @RequestBody CreateUserAccountRequest request) {
        return userAccountService.createAccount(request);
    }

    @PatchMapping("/{id}")
    public UserAccountResponse update(@PathVariable Long id, @RequestBody UpdateUserAccountRequest request) {
        return userAccountService.updateAccount(id, request);
    }
}