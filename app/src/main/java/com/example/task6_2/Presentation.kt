package com.example.task6_2

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ======================================================
// Presentation-слой: ViewModel (StateFlow) + Compose-экраны.
// Зависит только от UseCase из домена.
// ======================================================

// ----- UI state -----

sealed interface ListUiState {
    data object Loading : ListUiState
    data class Success(val items: List<Laureate>) : ListUiState
    data class Error(val message: String) : ListUiState
}

sealed interface DetailUiState {
    data object Loading : DetailUiState
    data class Success(val details: LaureateDetails) : DetailUiState
    data class Error(val message: String) : DetailUiState
}

// ----- ViewModel списка -----

class LaureatesViewModel(
    private val getLaureates: GetLaureatesUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow<ListUiState>(ListUiState.Loading)
    val state = _state.asStateFlow()

    private val _filter = MutableStateFlow(Filter())
    val filter = _filter.asStateFlow()

    init { load() }

    fun setYear(year: Int?) {
        _filter.update { it.copy(year = year) }
        load()
    }

    fun setCategory(category: String?) {
        _filter.update { it.copy(category = category) }
        load()
    }

    fun retry() = load()

    private fun load() {
        _state.value = ListUiState.Loading
        viewModelScope.launch {
            getLaureates(_filter.value).fold(
                onSuccess = { list ->
                    AppContainer.laureatesCache.clear()
                    list.forEach { AppContainer.laureatesCache[it.id] = it }
                    _state.value = ListUiState.Success(list)
                },
                onFailure = { e ->
                    _state.value = ListUiState.Error(e.message ?: "Неизвестная ошибка")
                }
            )
        }
    }
}

class DetailViewModel(
    private val getDetails: GetLaureateDetailsUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow<DetailUiState>(DetailUiState.Loading)
    val state = _state.asStateFlow()

    fun load(id: String, fallback: Laureate) {
        _state.value = DetailUiState.Loading
        viewModelScope.launch {
            getDetails(id, fallback).fold(
                onSuccess = { _state.value = DetailUiState.Success(it) },
                onFailure = { e -> _state.value = DetailUiState.Error(e.message ?: "Ошибка") }
            )
        }
    }
}

// ----- Простая фабрика VM, без Hilt -----

private val vmFactory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
        LaureatesViewModel::class.java -> LaureatesViewModel(AppContainer.getLaureates) as T
        DetailViewModel::class.java -> DetailViewModel(AppContainer.getLaureateDetails) as T
        else -> error("Unknown VM: $modelClass")
    }
}

// ----- Навигация (корневой Composable приложения) -----

@Composable
fun NobelApp() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = "list") {
        composable("list") {
            LaureatesListScreen(
                onOpen = { laureate -> navController.navigate("detail/${laureate.id}") }
            )
        }
        composable("detail/{id}") { backStack ->
            val id = backStack.arguments?.getString("id").orEmpty()
            LaureateDetailScreen(
                id = id,
                onBack = { navController.popBackStack() }
            )
        }
    }
}

// ----- Экран списка -----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LaureatesListScreen(onOpen: (Laureate) -> Unit) {
    val vm: LaureatesViewModel = viewModel(factory = vmFactory)
    val state by vm.state.collectAsState()
    val filter by vm.filter.collectAsState()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Нобелевские лауреаты") }) }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            FiltersBar(
                filter = filter,
                onYearChange = vm::setYear,
                onCategoryChange = vm::setCategory,
            )

            when (val s = state) {
                ListUiState.Loading -> CenterBox { CircularProgressIndicator() }
                is ListUiState.Error -> CenterBox {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Ошибка: ${s.message}")
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = vm::retry) { Text("Повторить") }
                    }
                }
                is ListUiState.Success -> {
                    if (s.items.isEmpty()) {
                        CenterBox { Text("Ничего не найдено") }
                    } else {
                        LazyColumn(Modifier.fillMaxSize()) {
                            items(s.items, key = { it.id + it.awardYear }) { l ->
                                LaureateRow(l, onClick = { onOpen(l) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FiltersBar(
    filter: Filter,
    onYearChange: (Int?) -> Unit,
    onCategoryChange: (String?) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        var yearText by remember(filter.year) { mutableStateOf(filter.year?.toString().orEmpty()) }
        OutlinedTextField(
            value = yearText,
            onValueChange = {
                yearText = it.filter(Char::isDigit).take(4)
                onYearChange(yearText.toIntOrNull())
            },
            label = { Text("Год") },
            modifier = Modifier.width(110.dp),
            singleLine = true,
        )
        Spacer(Modifier.width(12.dp))
        CategoryDropdown(
            selected = filter.category,
            onSelect = onCategoryChange,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryDropdown(
    selected: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = selected ?: "Все категории",
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Все категории") },
                onClick = { onSelect(null); expanded = false },
            )
            NobelCategories.forEach { cat ->
                DropdownMenuItem(
                    text = { Text(cat.replaceFirstChar { it.uppercase() }) },
                    onClick = { onSelect(cat); expanded = false },
                )
            }
        }
    }
}

@Composable
private fun LaureateRow(l: Laureate, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                text = l.fullName.ifBlank { "—" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${l.awardYear} · ${l.category}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (l.motivation.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = l.motivation.take(100) + if (l.motivation.length > 100) "…" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ----- Экран детализации -----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LaureateDetailScreen(id: String, onBack: () -> Unit) {
    // Базовые поля (имя, год, категория, мотивация) берём из общего кэша,
    // дополнительные (страна, место рождения) подгружаем по /laureate/{id}.
    val fallback = remember(id) { AppContainer.laureatesCache[id] }

    val vm: DetailViewModel = viewModel(factory = vmFactory)
    val state by vm.state.collectAsState()

    LaunchedEffect(id) {
        if (fallback != null) vm.load(id, fallback)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Лауреат") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                fallback == null -> CenterBox { Text("Откройте лауреата из списка") }
                state is DetailUiState.Loading -> CenterBox { CircularProgressIndicator() }
                state is DetailUiState.Error -> CenterBox {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Ошибка: ${(state as DetailUiState.Error).message}")
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { vm.load(id, fallback) }) { Text("Повторить") }
                    }
                }
                state is DetailUiState.Success -> DetailContent((state as DetailUiState.Success).details)
            }
        }
    }
}

@Composable
private fun DetailContent(d: LaureateDetails) {
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (d.portraitUrl != null) {
            AsyncImage(
                model = d.portraitUrl,
                contentDescription = d.fullName,
                modifier = Modifier.size(160.dp),
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = null,
                modifier = Modifier.size(120.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = d.fullName,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${d.awardYear} · ${d.category}",
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))

        InfoRow("Страна", d.birthCountry ?: "—")
        InfoRow("Место рождения", d.birthPlace ?: "—")

        if (d.motivation.isNotBlank()) {
            Spacer(Modifier.height(16.dp))
            Text("Мотивация", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(d.motivation)
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            label,
            modifier = Modifier.width(140.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun CenterBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) { content() }
    }
}
